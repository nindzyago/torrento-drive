# Torrento Drive

An Android TV app (`app/`), its torrent engine in Rust (`engine/`) and a webOS app (`webos/`). See README.md and CONTRIBUTING.md.

## One look for all Torrento apps

Torrento Drive and [Torrento Family](https://github.com/nindzyago/torrento-family) look alike on purpose. There is no shared
library; the same file lives in both.

- **Shared**: `app/src/main/java/…/ui/Style.kt` (typefaces, title style, corners, glow, frame and growth of what has the focus)
  and the fonts in `app/src/main/res/font` with their licences in `app/src/main/assets/font-licenses`. The file is the same in
  both apps but for the package name.
- **Each app's own**: colours (`Palette` in `ui/Theme.kt`: orange here, pink in Family), the logo, text sizes (`Type`), the
  screens themselves.
- **When the look changes in one app, make the same change in the other** in the same piece of work, with a release of both,
  unless the request names one app only. Then say that the two now differ.
- New screens take titles from `Heading`, corners from `Radius` and buttons from `TvButton`, not numbers of their own.
- The webOS app still has the earlier look (Roboto, pill buttons): `webos/app/style.css`.

To compare, with both repositories side by side (prints nothing when they match):

```bash
S=app/src/main/java/io/github/nindzyago
diff <(sed s/torrentodrive/X/ ../torrento-drive/$S/torrentodrive/ui/Style.kt) <(sed s/torrentofamily/X/ ../torrento-family/$S/torrentofamily/ui/Style.kt)
```
