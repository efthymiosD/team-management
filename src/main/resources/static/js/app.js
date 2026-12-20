/**
 * Progressive enhancements only (approved decision 6) — the app works
 * without this file; all state remains server-rendered.
 */
(function () {
  "use strict";

  // Invite link: copy to clipboard + Web Share (mockup §4).
  document.querySelectorAll(".js-copy-link").forEach(function (button) {
    button.addEventListener("click", function () {
      var link = document.querySelector("." + button.dataset.copyTarget);
      if (!link || !navigator.clipboard) {
        return;
      }
      navigator.clipboard.writeText(link.textContent.trim()).then(function () {
        var note = document.querySelector(".copy-note");
        if (note) {
          note.hidden = false;
        }
        button.classList.add("btn-copied");
      }).catch(function () {
        // Clipboard denied: the link is fully visible for manual copy.
      });
    });
  });

  document.querySelectorAll(".js-share-link").forEach(function (button) {
    if (!navigator.share) {
      button.hidden = true; // no native share → hide the ghost button
      return;
    }
    button.addEventListener("click", function () {
      navigator.share({ url: button.dataset.shareUrl }).catch(function () {
        // Share cancelled — nothing to do.
      });
    });
  });

  // Nationality combo: live flag preview next to the ISO code input.
  document.querySelectorAll("[data-country-combo]").forEach(function (combo) {
    var input = combo.querySelector(".combo-input");
    var flag = combo.querySelector("[data-country-flag]");
    if (!input || !flag) {
      return;
    }
    function flagEmoji(code) {
      if (!/^[A-Za-z]{2}$/.test(code)) {
        return null;
      }
      return String.fromCodePoint(
        0x1F1E6 + code.toUpperCase().charCodeAt(0) - 65,
        0x1F1E6 + code.toUpperCase().charCodeAt(1) - 65);
    }
    function update() {
      var emoji = flagEmoji(input.value);
      if (emoji) {
        flag.textContent = emoji;
        flag.classList.remove("combo-flag-empty");
      } else {
        flag.textContent = "";
        flag.classList.add("combo-flag-empty");
      }
    }
    input.addEventListener("input", update);
    update();
  });

  // Manual theme switch (mockup §11): swap the data-theme attribute + cookie
  // in place — no reload. Without JS each segment is a plain form POST.
  document.querySelectorAll(".ts-opt").forEach(function (segment) {
    segment.addEventListener("click", function (event) {
      var style = segment.value; // auto | light | dark
      if (style !== "auto" && style !== "light" && style !== "dark") {
        return; // let the no-JS form POST handle unexpected values
      }
      event.preventDefault();
      var root = document.documentElement;
      if (style === "auto") {
        root.removeAttribute("data-theme");
        document.cookie = "theme=auto;path=/;max-age=31536000;samesite=lax";
      } else {
        root.setAttribute("data-theme", style);
        document.cookie = "theme=" + style + ";path=/;max-age=31536000;samesite=lax";
      }
      document.querySelectorAll(".ts-opt").forEach(function (other) {
        other.setAttribute("aria-checked", String(other.value === style));
      });
    });
  });

  // Matches page (plan-v4 delta §5): the JS fills hidden offset-bearing
  // instants on submit; the visible controls keep their wall-clock display.
  // The offset is the VENUE ZONE's for the picked date (DST-correct via
  // Intl longOffset) — never the browser's local offset. Without JS the
  // offset-less values post as-is and the server interprets them in the
  // venue zone (same result by construction).
  function venueOffsetSuffix(dateString, zone) {
    try {
      // Noon UTC avoids the DST-transition hours when resolving the offset.
      var noonUtc = new Date(dateString + "T12:00:00Z");
      if (isNaN(noonUtc)) {
        return null;
      }
      var parts = new Intl.DateTimeFormat("en-US", {
        timeZone: zone, timeZoneName: "longOffset"
      }).formatToParts(noonUtc);
      var zonePart = parts.find(function (part) { return part.type === "timeZoneName"; });
      if (!zonePart || !zonePart.value) {
        return null;
      }
      var suffix = zonePart.value.replace("GMT", "");
      if (suffix === "") {
        return "+00:00";
      }
      return suffix.indexOf(":") === -1 ? suffix + ":00" : suffix;
    } catch (unresolvable) {
      return null;
    }
  }

  function appendHiddenInstant(form, name, instant) {
    var hidden = document.createElement("input");
    hidden.type = "hidden";
    hidden.name = name;
    hidden.value = instant;
    form.appendChild(hidden);
  }

  document.querySelectorAll("form[data-match-form]").forEach(function (form) {
    var zone = form.getAttribute("data-venue-zone") || "UTC";
    form.addEventListener("submit", function () {
      // Kick-off: date + slot select → hidden startsAtInstant; if Intl
      // cannot resolve the offset, the hidden field stays empty and the
      // offset-less venue-zone fallback applies (same result).
      var startDate = form.querySelector('input[name="startDate"]');
      var startTime = form.querySelector('select[name="startTime"]');
      if (startDate && startTime && startDate.value && startTime.value
          && !form.querySelector('input[name="startsAtInstant"]')) {
        var startSuffix = venueOffsetSuffix(startDate.value, zone);
        if (startSuffix !== null) {
          appendHiddenInstant(form, "startsAtInstant",
              startDate.value + "T" + startTime.value + ":00" + startSuffix);
        }
      }
      // closesAt: the free datetime-local → venue-zone offset-bearing
      // instant (hidden field carries the name; the visible control keeps
      // its wall-clock display).
      form.querySelectorAll("input[type=datetime-local]").forEach(function (input) {
        if (!input.name || form.querySelector(
            'input[type=hidden][name="' + input.name + '"]')) {
          return; // unnamed control or already converted (idempotent)
        }
        if (!input.value) {
          return;
        }
        var suffix = venueOffsetSuffix(input.value.slice(0, 10), zone);
        if (suffix === null) {
          return; // the raw offset-less value submits, the server falls back
        }
        appendHiddenInstant(form, input.name, input.value + ":00" + suffix);
        input.removeAttribute("name");
      });
    });
  });

  // Truthful UTC server render, progressive local rewrite (carried from the
  // approved mockups): the text becomes browser-local, the datetime
  // attribute stays canonical, the original UTC text moves into the title.
  var timezone = Intl.DateTimeFormat().resolvedOptions().timeZone;
  document.querySelectorAll("time[datetime]").forEach(function (time) {
    var date = new Date(time.getAttribute("datetime"));
    if (isNaN(date)) {
      return;
    }
    var local = date.toLocaleString(undefined, {
      weekday: "short", year: "numeric", month: "short", day: "numeric",
      hour: "2-digit", minute: "2-digit"
    });
    time.setAttribute("title", time.textContent);
    time.textContent = local + " (" + timezone + ")";
  });
})();
