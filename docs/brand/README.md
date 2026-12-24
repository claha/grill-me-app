# Brand

The launcher icon and colours for Grill Me, designed 2026-12-24. Both are wired into the app; the icon has not been checked on a device yet.

![Icon and palette in light and dark mode](icon/preview-light-dark.png)

## Icon

Four lines cross on the left, pass a short vertical divider, and run parallel on the right: messy thoughts in, structured thoughts out. There is a light and a dark version; **dark is the default**.

## Colours

The UI follows the system colour mode and uses the icon's colours. Keep Material You dynamic colour off, since it would replace them.

| Role | Light | Dark | Status |
|---|---|---|---|
| Text, lines, buttons | `#1B2A52` | `#C7D2FB` | Decided |
| Cards and icon tile | `#DCE3F9` | `#2C3148` | Decided |
| Page background | `#F3F5FD` | `#1E2233` | Suggested |

The app starts with these colours only. The POC's ochre (recommended answers) and red-orange (recording) accents are left out for now; revisit after seeing the app on a device.

Text contrast is 10.9:1 on the light tile, 8.6:1 on the dark tile, and at least 10.5:1 on the page backgrounds. Card and page colours are only 1.2:1 apart, so cards that must stand out need a border or spacing too.

## Ruled out

- Letter G or a wordmark in the icon
- Hand-drawn scribbles
- Terracotta or clay orange
- Barbecue imagery
- A divider that spans the whole icon

## Open questions

- Are the suggested page backgrounds approved?
- Should the launcher icon turn light in light mode? The files do this through `app/src/main/res/values-notnight/`; delete that folder to keep the icon dark everywhere. Launcher support is undocumented and untested.
- Should the divider get its own accent colour? It currently matches the lines.

## Files

- `icon/`: master SVGs and PNG renders, including the Play Store icon
- `app/src/main/res/`: the Android icon resources (`mipmap-*`, `drawable/`, `ic_launcher_colors.xml`)
- `app/src/main/java/com/claha/grillme/ui/Theme.kt`: the palette in code

Keep the `mipmap-*dpi` PNGs: minSdk 24 includes Android 7, which has no adaptive icons.

At 48 px the crossed lines start to blur. If the icon looks weak on a real device, try a heavier line weight.
