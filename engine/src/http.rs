//! Gives players a torrent file as `http://127.0.0.1:<port>/<token>/<info hash>/<file id>/<name>`, with ranges.
//! The random token keeps other apps on the device out.

use std::{io::SeekFrom, sync::Arc, time::Duration};

use anyhow::{Context, bail};
use tokio::{
    io::{AsyncBufReadExt, AsyncReadExt, AsyncSeekExt, AsyncWriteExt, BufReader},
    net::{TcpListener, TcpStream},
};

use crate::Engine;

pub async fn serve(listener: TcpListener, engine: Arc<Engine>) {
    loop {
        match listener.accept().await {
            Ok((socket, _)) => {
                let engine = engine.clone();
                tokio::spawn(async move {
                    if let Err(e) = answer(socket, &engine).await {
                        tracing::debug!("stream request: {e:#}");
                    }
                });
            }
            Err(_) => tokio::time::sleep(Duration::from_millis(200)).await,
        }
    }
}

/// One request per connection: a player opens a new one for every seek anyway.
async fn answer(socket: TcpStream, engine: &Arc<Engine>) -> anyhow::Result<()> {
    socket.set_nodelay(true)?;
    let (rd, mut wr) = socket.into_split();
    let mut lines = BufReader::new(rd.take(16 * 1024)).lines();
    let first = lines.next_line().await?.context("empty request")?;
    let mut range = None;
    while let Some(line) = lines.next_line().await? {
        if line.is_empty() {
            break;
        }
        if let Some((name, value)) = line.split_once(':')
            && name.eq_ignore_ascii_case("range")
        {
            range = Some(value.trim().to_owned());
        }
    }
    let mut words = first.split(' ');
    let (method, path) = (words.next().unwrap_or(""), words.next().unwrap_or(""));
    let mut parts = path.trim_start_matches('/').split('/');
    let (token, hash, file) = (parts.next(), parts.next(), parts.next().and_then(|f| f.parse().ok()));
    let (Some(hash), Some(file), true) = (hash, file, token == Some(engine.token())) else {
        wr.write_all(b"HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\nConnection: close\r\n\r\n").await?;
        return Ok(());
    };
    if method != "GET" && method != "HEAD" {
        bail!("method {method}");
    }
    let mut reader = match engine.read(hash, file).await {
        Ok(reader) => reader,
        Err(e) => {
            wr.write_all(b"HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\nConnection: close\r\n\r\n").await?;
            return Err(e);
        }
    };
    let len = reader.file.len;
    let kind = content_type(&reader.file.path);
    let stream = reader.stream()?;
    let span = match range.as_deref().map(|r| parse_range(r, len)) {
        Some(None) => {
            wr.write_all(format!("HTTP/1.1 416 Range Not Satisfiable\r\nContent-Range: bytes */{len}\r\nContent-Length: 0\r\nConnection: close\r\n\r\n").as_bytes()).await?;
            return Ok(());
        }
        Some(Some(span)) => Some(span),
        None => None,
    };
    let (start, end) = span.unwrap_or((0, len));
    let status = match span {
        Some(_) => format!("206 Partial Content\r\nContent-Range: bytes {start}-{}/{len}", end - 1),
        None => "200 OK".into(),
    };
    wr.write_all(
        format!("HTTP/1.1 {status}\r\nContent-Type: {kind}\r\nAccept-Ranges: bytes\r\nContent-Length: {}\r\nConnection: close\r\n\r\n", end - start).as_bytes(),
    )
    .await?;
    if method == "GET" {
        stream.seek(SeekFrom::Start(start)).await?;
        let mut left = end - start;
        let mut buf = vec![0u8; 64 * 1024];
        while left > 0 {
            let want = buf.len().min(left as usize);
            // while a piece is on its way the player may hang up (a seek): notice it instead of holding the stream
            let n = tokio::select! {
                n = stream.read(&mut buf[..want]) => n?,
                _ = hung_up(&mut lines) => return Ok(()),
            };
            if n == 0 {
                bail!("the stream ended early");
            }
            wr.write_all(&buf[..n]).await?;
            left -= n as u64;
        }
    }
    wr.shutdown().await?;
    Ok(())
}

async fn hung_up<R: tokio::io::AsyncBufRead + Unpin>(lines: &mut tokio::io::Lines<R>) {
    while let Ok(Some(_)) = lines.next_line().await {}
}

/// Some players choose how to open a stream by this.
fn content_type(path: &str) -> &'static str {
    match path.rsplit('.').next().unwrap_or("").to_ascii_lowercase().as_str() {
        "mkv" => "video/x-matroska",
        "webm" => "video/webm",
        "mp4" | "m4v" => "video/mp4",
        "mov" => "video/quicktime",
        "avi" => "video/x-msvideo",
        "wmv" => "video/x-ms-wmv",
        "ts" | "m2ts" => "video/mp2t",
        "mpg" | "mpeg" => "video/mpeg",
        _ => "application/octet-stream",
    }
}

/// `bytes=a-b`, `bytes=a-` or `bytes=-n` as a half-open span; None if it lies outside the file.
fn parse_range(value: &str, len: u64) -> Option<(u64, u64)> {
    let (from, to) = value.strip_prefix("bytes=")?.split(',').next()?.trim().split_once('-')?;
    let (start, end) = if from.is_empty() {
        (len.saturating_sub(to.parse().ok()?), len)
    } else {
        let last: u64 = if to.is_empty() { u64::MAX } else { to.parse().ok()? };
        (from.parse().ok()?, last.saturating_add(1).min(len))
    };
    (start < end).then_some((start, end))
}

#[cfg(test)]
mod tests {
    use super::parse_range;

    #[test]
    fn ranges() {
        assert_eq!(parse_range("bytes=0-", 100), Some((0, 100)));
        assert_eq!(parse_range("bytes=10-19", 100), Some((10, 20)));
        assert_eq!(parse_range("bytes=90-500", 100), Some((90, 100)));
        assert_eq!(parse_range("bytes=-5", 100), Some((95, 100)));
        assert_eq!(parse_range("bytes=100-", 100), None);
        assert_eq!(parse_range("bytes=x", 100), None);
    }
}
