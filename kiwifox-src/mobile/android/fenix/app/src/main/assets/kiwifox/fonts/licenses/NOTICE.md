# KiwiFox coding fonts

Offered in Settings > Customize > Toolbar themes > Style > Font, and used by the Code stream wallpaper.
All four are from https://github.com/google/fonts (ofl/), variable-weight TTF, unchanged except for the
file name (the `[wght]` suffix is dropped). Each is under the SIL Open Font License 1.1; the license
text with each font's copyright is in this folder.

- `JetBrainsMono.ttf`: JetBrains Mono, Copyright 2020 The JetBrains Mono Project Authors (OFL-JetBrainsMono.txt).
- `FiraCode.ttf`: Fira Code, Copyright 2014-2020 The Fira Code Project Authors (OFL-FiraCode.txt).
- `CascadiaCode.ttf`: Cascadia Code, Copyright (c) 2019 - Present, Microsoft Corporation, with Reserved
  Font Name Cascadia Code (OFL-CascadiaCode.txt).
- `SourceCodePro.ttf`: Source Code Pro, Copyright 2010, 2012 Adobe Systems Incorporated, with Reserved Font Name 'Source'
  (OFL-SourceCodePro.txt).

## Downloaded on first use

These are not in the app. KiwiFox downloads one the first time a theme or the font picker asks for it,
from the same repository (https://github.com/google/fonts, ofl/<name>/, which also holds each font's
OFL.txt), and keeps it with the imported fonts: Victor Mono, Geist Mono, IBM Plex Mono, Inconsolata,
Martian Mono, Red Hat Mono, Sometype Mono, Space Mono. See KiwiFonts.kt for the exact files.
