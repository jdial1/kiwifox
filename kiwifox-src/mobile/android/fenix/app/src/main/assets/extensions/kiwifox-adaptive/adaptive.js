/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

/*
 * KiwiFox adaptive toolbar color: tells the app the color of the page in this tab, so the
 * "Adaptive (website color)" theme can paint the toolbar in it (KiwiAdaptive.kt).
 *
 * The color is the page's <meta name="theme-color"> (the one whose media query matches), else the
 * background of the element at the top of the page, else of <body> / <html>, else white (the
 * default page background). Sent again when the head changes (SPA navigation, theme-color updates),
 * when the color scheme changes and when the page comes back from the back/forward cache.
 */
"use strict";

(function () {
  const APP = "KiwiFoxAdaptive";
  const OPAQUE = 230; // alpha (0-255) from which a color counts as the page's background
  let canvas = null;
  let last = undefined;
  let timer = null;

  // Any CSS color (names, hex, rgb(), hsl(), oklch()...) as [r, g, b, a], by painting one pixel.
  function rgba(value) {
    if (!value) {
      return null;
    }
    if (!canvas) {
      canvas = document.createElement("canvas");
      canvas.width = 1;
      canvas.height = 1;
    }
    const ctx = canvas.getContext("2d", { willReadFrequently: true });
    if (!ctx) {
      return null;
    }
    ctx.fillStyle = "#010203";
    const before = ctx.fillStyle;
    ctx.fillStyle = value;
    if (ctx.fillStyle === before && value.trim().toLowerCase() !== "#010203") {
      return null; // not a color: fillStyle keeps its old value
    }
    ctx.clearRect(0, 0, 1, 1);
    ctx.fillRect(0, 0, 1, 1);
    return Array.from(ctx.getImageData(0, 0, 1, 1).data);
  }

  function hex(c) {
    return "#" + c.slice(0, 3).map(n => n.toString(16).padStart(2, "0")).join("");
  }

  function opaqueColor(value) {
    const c = rgba(value);
    return c && c[3] >= OPAQUE ? hex(c) : null;
  }

  function themeColor() {
    for (const meta of document.querySelectorAll('meta[name="theme-color" i]')) {
      const media = meta.getAttribute("media");
      if (media && !window.matchMedia(media).matches) {
        continue;
      }
      const color = opaqueColor(meta.getAttribute("content"));
      if (color) {
        return color;
      }
    }
    return null;
  }

  function backgroundOf(element) {
    for (let e = element; e && e.nodeType === Node.ELEMENT_NODE; e = e.parentElement) {
      const color = opaqueColor(getComputedStyle(e).backgroundColor);
      if (color) {
        return color;
      }
    }
    return null;
  }

  function pageColor() {
    const top = document.elementFromPoint(Math.floor(window.innerWidth / 2), 1);
    return (
      backgroundOf(top) ||
      backgroundOf(document.body) ||
      backgroundOf(document.documentElement) ||
      "#ffffff"
    );
  }

  function send(force) {
    let color = null;
    try {
      color = themeColor() || pageColor();
    } catch (e) {
      color = null;
    }
    if (!force && color === last) {
      return;
    }
    last = color;
    browser.runtime
      .sendNativeMessage(APP, { color, url: document.location.href })
      .catch(() => {});
  }

  function later(force) {
    clearTimeout(timer);
    timer = setTimeout(() => send(force), 250);
  }

  send(true);
  window.addEventListener("load", () => later(false));
  window.addEventListener("pageshow", event => {
    if (event.persisted) {
      send(true);
    }
  });
  document.addEventListener("visibilitychange", () => {
    if (document.visibilityState === "visible") {
      send(true);
    }
  });
  window
    .matchMedia("(prefers-color-scheme: dark)")
    .addEventListener("change", () => later(false));
  if (document.head) {
    new MutationObserver(() => later(false)).observe(document.head, {
      childList: true,
      subtree: true,
      attributes: true,
      attributeFilter: ["content", "media"],
    });
  }
})();
