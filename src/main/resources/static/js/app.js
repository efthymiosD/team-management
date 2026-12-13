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

  // Matches page: datetime-local values post as OFFSET-BEARING ISO instants
  // (design D): a hidden field carries the instant and the visible control
  // loses its name — browsers sanitize non-conforming datetime-local values
  // at submission, so mutating the visible value posts EMPTY. Without JS the
  // offset-less value posts as-is and is interpreted as UTC server-side.
  document.querySelectorAll("form[data-match-form]").forEach(function (form) {
    form.addEventListener("submit", function () {
      form.querySelectorAll("input[type=datetime-local]").forEach(function (input) {
        if (!input.name || form.querySelector(
            'input[type=hidden][name="' + input.name + '"]')) {
          return; // unnamed control or already converted (idempotent)
        }
        if (!input.value) {
          return;
        }
        var date = new Date(input.value);
        if (isNaN(date)) {
          return; // unparseable: the raw value submits, the server reports it
        }
        var offsetMinutes = -date.getTimezoneOffset();
        var sign = offsetMinutes >= 0 ? "+" : "-";
        var absolute = Math.abs(offsetMinutes);
        var pad = function (value) { return String(value).padStart(2, "0"); };
        var localWallClock = new Date(date.getTime() - offsetMinutes * 60000);
        var instant = localWallClock.toISOString().slice(0, 19) + sign
          + pad(Math.floor(absolute / 60)) + ":" + pad(absolute % 60);
        var hidden = document.createElement("input");
        hidden.type = "hidden";
        hidden.name = input.name;
        hidden.value = instant;
        form.appendChild(hidden);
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
