#!/usr/bin/env python3
"""Make the bundled Catppuccin theme: Latte in light mode, Mocha in dark mode, Mauve accent.

Writes two files:
  themes-desktop/manifests/catppuccin.json  desktop theme manifest (gen-bundled.sh converts it too)
  theme/catppuccin.json                      the converted KiwiFox theme

The manifest uses the key mapping of catppuccin/firefox (main.js), and the colors come from
catppuccin/palette (palette.json). The conversion follows ThemeConverter.roles() (converter 4) for
a theme that sets every key opaque, so gen-bundled.sh gives the same result.

Usage: python tools/catppuccin_theme.py [accent]   (default: mauve)
"""
import json
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent

# catppuccin/palette v1 (palette.json), the colors that the Firefox theme uses.
PALETTE = {
    "latte": {"base": "#EFF1F5", "mantle": "#E6E9EF", "crust": "#DCE0E8", "text": "#4C4F69", "overlay0": "#9CA0B0",
              "rosewater": "#DC8A78", "flamingo": "#DD7878", "pink": "#EA76CB", "mauve": "#8839EF", "red": "#D20F39",
              "maroon": "#E64553", "peach": "#FE640B", "yellow": "#DF8E1D", "green": "#40A02B", "teal": "#179299",
              "sky": "#04A5E5", "sapphire": "#209FB5", "blue": "#1E66F5", "lavender": "#7287FD"},
    "mocha": {"base": "#1E1E2E", "mantle": "#181825", "crust": "#11111B", "text": "#CDD6F4", "overlay0": "#6C7086",
              "rosewater": "#F5E0DC", "flamingo": "#F2CDCD", "pink": "#F5C2E7", "mauve": "#CBA6F7", "red": "#F38BA8",
              "maroon": "#EBA0AC", "peach": "#FAB387", "yellow": "#F9E2AF", "green": "#A6E3A1", "teal": "#94E2D5",
              "sky": "#89DCEB", "sapphire": "#74C7EC", "blue": "#89B4FA", "lavender": "#B4BEFE"},
}

# Desktop's own new tab card colors where ntp_card_background is unset (ThemeConverter DESKTOP_LIGHT / DARK).
DESKTOP_CARD = {"latte": "#FFFFFF", "mocha": "#252428"}


def manifest_colors(p: dict, accent: str) -> dict:
    """catppuccin/firefox main.js, without the sidebar keys (Android has no sidebar)."""
    a = p[accent]
    return {
        "toolbar": p["base"], "toolbar_text": p["text"], "frame": p["crust"], "tab_background_text": p["text"],
        "toolbar_field": p["mantle"], "toolbar_field_text": p["text"], "tab_line": a, "popup": p["base"],
        "popup_text": p["text"], "button_background_active": p["overlay0"], "frame_inactive": p["crust"],
        "icons_attention": a, "icons": a, "ntp_background": p["crust"], "ntp_text": p["text"],
        "popup_border": a, "popup_highlight_text": p["text"], "popup_highlight": p["overlay0"],
        "tab_background_separator": a, "tab_loading": a, "tab_selected": p["base"], "tab_text": p["text"],
        "toolbar_bottom_separator": p["base"], "toolbar_field_border_focus": a, "toolbar_field_border": p["base"],
        "toolbar_field_focus": p["base"], "toolbar_field_highlight_text": p["base"], "toolbar_field_highlight": a,
        "toolbar_field_separator": a, "toolbar_vertical_separator": a,
    }


def lum(hex_: str) -> float:
    def ch(v: int) -> float:
        c = v / 255
        return c / 12.92 if c <= 0.03928 else ((c + 0.055) / 1.055) ** 2.4
    r, g, b = (int(hex_[i:i + 2], 16) for i in (1, 3, 5))
    return 0.2126 * ch(r) + 0.7152 * ch(g) + 0.0722 * ch(b)


def contrast(x: str, y: str) -> float:
    a, b = sorted((lum(x), lum(y)), reverse=True)
    return (a + 0.05) / (b + 0.05)


def roles(c: dict, flavour: str) -> dict:
    """ThemeConverter.roles() for opaque colors."""
    bar, field, text = c["toolbar"], c["toolbar_field"], c["toolbar_field_text"]
    assert contrast(text, field) >= 4.5 and contrast(text, bar) >= 3.0, (flavour, "URL text not readable")
    r = {k: bar for k in ("background", "surface", "surfaceBright", "surfaceContainer", "surfaceContainerLow",
                          "surfaceContainerLowest")}
    r["surfaceContainerHigh"] = r["surfaceContainerHighest"] = field
    for k in ("onBackground", "onSurface", "onSurfaceVariant"):
        r[k] = text
    r["primary"] = r["tertiary"] = c["toolbar_field_border_focus"]
    r["fieldBorder"] = c["toolbar_field_border"]
    r["fieldFocus"] = c["toolbar_field_focus"]
    r["ntpBackground"] = c["ntp_background"]
    r["ntpText"] = c["ntp_text"]
    r["ntpCard"] = DESKTOP_CARD[flavour]
    r["popup"] = c["popup"]
    r["popupText"] = c["popup_text"]
    r["popupHighlight"] = c["popup_highlight"]
    r["popupHighlightText"] = c["popup_highlight_text"]
    r["popupBorder"] = c["popup_border"]
    r["fieldBorderFocus"] = c["toolbar_field_border_focus"]
    r["frame"] = c["frame"]
    r["tabSelected"] = c["tab_selected"]
    r["tabText"] = c["tab_text"]
    r["tabBackgroundText"] = c["tab_background_text"]
    r["tabLine"] = c["tab_line"]
    r["icons"] = c["icons"]
    r["iconsAttention"] = c["icons_attention"]
    return r


def main() -> None:
    accent = sys.argv[1] if len(sys.argv) > 1 else "mauve"
    light = manifest_colors(PALETTE["latte"], accent)
    dark = manifest_colors(PALETTE["mocha"], accent)
    manifest = {
        "manifest_version": 2,
        "name": "Catppuccin",
        "version": "1.0",
        "_note": f"catppuccin/firefox (main.js key mapping) with the catppuccin/palette colors: Latte light, "
                 f"Mocha dark, {accent.capitalize()} accent. Made by tools/catppuccin_theme.py.",
        "theme": {"colors": light},
        "dark_theme": {"colors": dark},
    }
    theme = {"_source": "catppuccin", "name": "Catppuccin", "light": roles(light, "latte"),
             "dark": roles(dark, "mocha"), "converter": 4}
    for path, data in ((ROOT / "themes-desktop/manifests/catppuccin.json", manifest),
                       (ROOT / "theme/catppuccin.json", theme)):
        path.write_text(json.dumps(data, indent=2) + "\n", encoding="utf-8")
        print("wrote", path.relative_to(ROOT))


if __name__ == "__main__":
    main()
