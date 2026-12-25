//! The bridge to Kotlin: `start(context, folder, cache)` once, then blocking calls that take and return JSON.
//! Kotlin side: app/src/main/java/io/github/nindzyago/torrentodrive/engine/Engine.kt

use std::sync::{Arc, OnceLock};

use anyhow::Context;
use jni::{
    EnvUnowned,
    errors::ThrowRuntimeExAndDefault,
    objects::{JByteArray, JClass, JObject, JString},
    sys::{jint, jlong, jstring},
};
use serde::Serialize;
use tokio::runtime::Runtime;

use crate::Engine;

static RUNTIME: OnceLock<Runtime> = OnceLock::new();
static ENGINE: OnceLock<Arc<Engine>> = OnceLock::new();

fn running() -> anyhow::Result<(&'static Runtime, &'static Arc<Engine>)> {
    RUNTIME.get().zip(ENGINE.get()).context("the engine isn't running")
}

/// `{"ok": …}` or `{"error": "…"}`: Kotlin turns the second into an exception.
fn reply<T: Serialize>(result: anyhow::Result<T>) -> String {
    match result {
        Ok(ok) => serde_json::json!({ "ok": ok }),
        Err(e) => serde_json::json!({ "error": format!("{e:#}") }),
    }
    .to_string()
}

macro_rules! bridge {
    ($name:ident, |$env:ident $(, $arg:ident: $ty:ty)*| $body:expr) => {
        #[unsafe(no_mangle)]
        pub extern "system" fn $name<'l>(mut env: EnvUnowned<'l>, _class: JClass<'l> $(, $arg: $ty)*) -> jstring {
            env.with_env(|$env| -> jni::errors::Result<jstring> {
                let answer: String = $body;
                Ok($env.new_string(answer)?.into_raw())
            })
            .resolve::<ThrowRuntimeExAndDefault>()
        }
    };
}

bridge!(Java_io_github_nindzyago_torrentodrive_engine_Native_start, |env, context: JObject<'l>, folder: JString<'l>, cache: jlong| {
    let folder = folder.try_to_string(env)?;
    // TLS uses the certificates Android trusts
    rustls_platform_verifier::android::init_with_env(env, context)?;
    reply((|| {
        if ENGINE.get().is_none() {
            let runtime = tokio::runtime::Builder::new_multi_thread().worker_threads(4).enable_all().build()?;
            let engine = runtime.block_on(Engine::start(folder.into(), cache as u64))?;
            let _ = RUNTIME.set(runtime);
            let _ = ENGINE.set(engine);
        }
        Ok(true)
    })())
});

bridge!(Java_io_github_nindzyago_torrentodrive_engine_Native_find, |env, title: JString<'l>| {
    let title = title.try_to_string(env)?;
    reply(running().map(|(rt, engine)| {
        let _guard = rt.enter();
        engine.find(&title)
    }))
});

bridge!(Java_io_github_nindzyago_torrentodrive_engine_Native_addFile, |env, torrent: JByteArray<'l>, title: JString<'l>| {
    let (bytes, title) = (env.convert_byte_array(&torrent)?, title.try_to_string(env)?);
    reply(running().and_then(|(rt, engine)| {
        let _guard = rt.enter();
        engine.add_file(&bytes, &title)
    }))
});

bridge!(Java_io_github_nindzyago_torrentodrive_engine_Native_addLink, |env, link: JString<'l>, title: JString<'l>| {
    let (link, title) = (link.try_to_string(env)?, title.try_to_string(env)?);
    reply(running().and_then(|(rt, engine)| rt.block_on(engine.add_link(&link, &title))))
});

bridge!(Java_io_github_nindzyago_torrentodrive_engine_Native_status, |env, hash: JString<'l>| {
    let hash = hash.try_to_string(env)?;
    reply(running().and_then(|(rt, engine)| {
        let _guard = rt.enter();
        engine.status(&hash)
    }))
});

bridge!(Java_io_github_nindzyago_torrentodrive_engine_Native_preload, |env, hash: JString<'l>, file: jint| {
    let hash = hash.try_to_string(env)?;
    reply(running().and_then(|(rt, engine)| rt.block_on(engine.preload(&hash, file as usize))))
});

bridge!(Java_io_github_nindzyago_torrentodrive_engine_Native_stopPreload, |env, hash: JString<'l>| {
    let hash = hash.try_to_string(env)?;
    reply(running().map(|(_, engine)| engine.stop_preload(&hash)))
});

bridge!(Java_io_github_nindzyago_torrentodrive_engine_Native_url, |env, hash: JString<'l>, file: jint, name: JString<'l>| {
    let (hash, name) = (hash.try_to_string(env)?, name.try_to_string(env)?);
    reply(running().map(|(_, engine)| engine.url(&hash, file as usize, &name)))
});

bridge!(Java_io_github_nindzyago_torrentodrive_engine_Native_busy, |env| {
    reply(running().map(|(_, engine)| engine.busy()))
});
