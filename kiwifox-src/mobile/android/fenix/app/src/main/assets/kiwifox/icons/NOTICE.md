# KiwiFox icon packs

Toolbar icon packs offered in Settings > Customize > Toolbar themes > Icon pack.

- `chrome/`: Material Symbols (Outlined, 24 px) by Google, from
  https://github.com/google/material-design-icons, Apache License 2.0
  (https://www.apache.org/licenses/LICENSE-2.0). Unchanged.
- `edge/`: Fluent UI System Icons (Regular, 24 px) by Microsoft, from
  https://github.com/microsoft/fluentui-system-icons, MIT License
  (Copyright (c) 2020 Microsoft Corporation). Changed: the fixed `#212121` fill is `currentColor`,
  so the icons take the toolbar's icon color.

The pack names say which browser's look they are close to; KiwiFox is not affiliated with Google or
Microsoft. File names are KiwiFox icon keys (see CssIconExtractor.BUTTONS).

Added 2026-12-19:

- `brave/`: Brave's Leo icons by Brave Software, from https://github.com/brave/leo (icons/),
  Mozilla Public License 2.0 (https://mozilla.org/MPL/2.0/). Changed: the fixed fill color is
  `currentColor`. Keys: back = browser-back, forward = browser-forward, reload = browser-refresh,
  stop = close, home = browser-home, menu = more-vertical, newtab = plus-add,
  bookmark = browser-bookmark-normal, shield = shield-done, translate = product-translate.
- `duckduckgo/`: DuckDuckGo's Android design system icons by DuckDuckGo, from
  https://github.com/duckduckgo/Android (android-design-system/design-system/src/main/res/drawable),
  Apache License 2.0. Changed: converted from Android vector XML to SVG (same path data), fill
  `currentColor`. The set has no home, reader or translate icon; Firefox's are used for those.
- `rounded/`: Material Symbols Rounded (24 px) by Google, from
  https://github.com/google/material-design-icons, Apache License 2.0. Unchanged.
- `phosphor/`: Phosphor Icons (Regular) by Phosphor Icons, from https://github.com/phosphor-icons/core,
  MIT License (Copyright (c) 2023 Phosphor Icons). Unchanged.

KiwiFox is not affiliated with Brave Software or DuckDuckGo.
