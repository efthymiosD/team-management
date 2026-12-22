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

  // Matches form (plan-v5 §4): the enforced day+slot entry needs NO hidden
  // instant — the server resolves the kick-off from startDate+startTime and
  // re-validates authoritatively. Progressive JS adds two enhancements:
  // (1) the slot list refetches when the picked day (or team) changes, via
  // the member-gated REQ-22 endpoint; (2) the close-preset preview computes
  // the resolved close from the venue-zone start (cosmetic only — the
  // server's flash restates it).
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

  document.querySelectorAll("form[data-match-form]").forEach(function (form) {
    var zone = form.getAttribute("data-venue-zone") || "UTC";
    var teamPicker = form.querySelector('select[name="teamId"]');
    var daySelect = form.querySelector('select[name="startDate"]');
    var slotSelect = form.querySelector('select[name="startTime"]');

    function slotsTeam() {
      // Team-scoped forms pin the team; the aggregate uses the picked team.
      var pinned = form.getAttribute("data-slots-team");
      return pinned === "dynamic" && teamPicker ? teamPicker.value : pinned;
    }

    function refetchSlots() {
      var teamId = slotsTeam();
      var day = daySelect ? daySelect.value : "";
      if (!teamId || !day) {
        return;
      }
      // The SESSION-chain route on the page's own controller: the browser's
      // fetch carries the session cookie, not a Bearer token (the /api/**
      // endpoint is the JWT resource server — a cross-chain call would 401).
      fetch("/teams/" + teamId + "/kick-off-slots?date=" + day, {
        headers: { "Accept": "application/json" }
      }).then(function (response) {
        return response.ok ? response.json() : null;
      }).then(function (slots) {
        if (!slotSelect || !slots) {
          return;
        }
        var previous = slotSelect.value;
        slotSelect.innerHTML = "";
        var placeholder = document.createElement("option");
        placeholder.value = "";
        placeholder.disabled = true;
        placeholder.textContent = "— select —";
        slotSelect.appendChild(placeholder);
        slots.forEach(function (slot) {
          var option = document.createElement("option");
          option.value = slot;
          option.textContent = slot;
          slotSelect.appendChild(option);
        });
        // The picked slot stays marked when the fresh list still offers it;
        // otherwise the placeholder returns and the server's honest
        // stale-slot check covers any stale post.
        if (previous && slots.indexOf(previous) !== -1) {
          slotSelect.value = previous;
        } else {
          slotSelect.selectedIndex = 0;
        }
      }).catch(function () {
        // Refetch failed: the server-rendered list stays — no-JS truth holds.
      });
    }

    if (daySelect) {
      daySelect.addEventListener("change", refetchSlots);
    }
    if (teamPicker) {
      teamPicker.addEventListener("change", function () {
        if (daySelect && daySelect.value) {
          refetchSlots();
        }
      });
    }

    // The preset preview (cosmetic): resolved close = venue-zone start −
    // duration, formatted for the browser.
    var preview = form.querySelector("#matchClosePreview");
    var hint = form.querySelector("#matchCloseHint");
    if (preview && hint) {
      hint.hidden = true;
      form.querySelectorAll('input[name="closesPreset"]').forEach(function (radio) {
        radio.addEventListener("change", function () {
          if (!daySelect || !slotSelect || !daySelect.value || !slotSelect.value) {
            return;
          }
          var suffix = venueOffsetSuffix(daySelect.value, zone);
          if (suffix === null) {
            return;
          }
          var kickoff = new Date(daySelect.value + "T" + slotSelect.value + ":00" + suffix);
          if (isNaN(kickoff)) {
            return;
          }
          var minutes = { KICKOFF: 0, ONE_HOUR: 60, TWO_HOURS: 120, SIX_HOURS: 360,
            TWENTY_FOUR_HOURS: 1440 }[radio.value];
          if (minutes === undefined) {
            return;
          }
          var close = new Date(kickoff.getTime() - minutes * 60000);
          var label = radio.value === "KICKOFF" ? radio.parentNode.textContent
              : (-minutes / 60) + " h before kick-off";
          preview.textContent = close.toLocaleString(undefined, {
            weekday: "short", year: "numeric", month: "short", day: "numeric",
            hour: "2-digit", minute: "2-digit"
          }) + " — " + label;
          preview.hidden = false;
        });
      });
    }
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
