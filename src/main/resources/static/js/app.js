/**
 * Progressive enhancements only — the app works
 * without this file; all state remains server-rendered.
 */
(function () {
  "use strict";

  // Invite link: copy to clipboard + Web Share.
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

  // Import success list (FEAT-003): per-row copy is SCOPED to its list item
  // (no global class collisions), plus one "copy all links" button. No-JS
  // fallback: the codes stay fully visible and selectable.
  document.querySelectorAll(".js-row-copy").forEach(function (button) {
    button.addEventListener("click", function () {
      var row = button.closest("li");
      var link = row && row.querySelector("code");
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

  document.querySelectorAll(".js-copy-all-links").forEach(function (button) {
    button.addEventListener("click", function () {
      if (!navigator.clipboard) {
        return;
      }
      var links = Array.prototype.slice
        .call(document.querySelectorAll(".invite-list code"))
        .map(function (code) { return code.textContent.trim(); });
      if (links.length === 0) {
        return;
      }
      navigator.clipboard.writeText(links.join("\n")).then(function () {
        var note = document.querySelector(".copy-note");
        if (note) {
          note.hidden = false;
        }
        button.classList.add("btn-copied");
      }).catch(function () {
        // Clipboard denied: the links stay fully visible for manual copy.
      });
    });
  });

  // Import payload preview (FEAT-003): DISPLAY-ONLY. A soft "N players /
  // M games detected" line with the DISPLAY normalization (00 → +, spaces
  // stripped) — the SERVER stays the single source of truth; validation,
  // bounds, duplicate detection and every error still arrive as server
  // flashes. A malformed payload shows a soft hint; submit proceeds unchanged.
  document.querySelectorAll("textarea[data-import-preview]").forEach(function (area) {
    var note = area.closest(".field").querySelector("[data-import-preview-note]");
    if (!note) {
      return;
    }
    var kind = area.dataset.importPreview;
    function displayPhone(raw) {
      var unified = String(raw).replace(/[\s()\-]/g, "");
      return unified.indexOf("00") === 0 ? "+" + unified.slice(2) : unified;
    }
    function update() {
      var text = area.value.trim();
      if (!text) {
        note.hidden = true;
        return;
      }
      try {
        var parsed = JSON.parse(text);
        // BOTH shapes: the bare array and the canonical REST body
        // ({"players":[…]} / {"games":[…]}) — display-only, server decides.
        var rows = Array.isArray(parsed) ? parsed
          : (parsed && Array.isArray(parsed.players) ? parsed.players
            : (parsed && Array.isArray(parsed.games) ? parsed.games : null));
        if (!rows) {
          throw new Error("unexpected shape");
        }
        if (kind === "players") {
          var phones = rows.map(function (row) { return row.phone; })
            .filter(function (phone) { return !!phone; })
            .map(displayPhone);
          var names = rows.map(function (row) { return row.fullName; })
            .filter(function (name) { return !!name; });
          note.textContent = names.length + " player(s) detected — " + names.slice(0, 5).join(", ") +
            (names.length > 5 ? "…" : "") + " · phones: " + phones.slice(0, 3).join(", ") +
            (phones.length > 3 ? "…" : "");
        } else {
          var kickOffs = rows.map(function (row) { return row.kickOff || null; })
            .filter(function (value) { return !!value; });
          note.textContent = rows.length + " game(s) detected · kick-offs: " +
            kickOffs.slice(0, 3).join(", ") + (kickOffs.length > 3 ? "…" : "");
        }
        note.hidden = false;
      } catch (unparseable) {
        note.textContent = "can't preview yet — the server validates on submit";
        note.hidden = false;
      }
    }
    area.addEventListener("input", update);
    update();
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

  // Manual theme switch: swap the data-theme attribute + cookie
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

  // Matches form: the enforced day+slot entry needs NO hidden
  // instant — the server resolves the kick-off from startDate+startTime and
  // re-validates authoritatively. Progressive JS adds two enhancements:
  // (1) the slot list refetches when the picked day (or team) changes, via
  // the member-gated slots endpoint; (2) the close-preset preview computes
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

  function localizeMatchTimes(schedules, deadlines) {
    if (!schedules.length && !deadlines.length) {
      return;
    }
    var dateFormat = new Intl.DateTimeFormat(document.documentElement.lang || undefined, {
      weekday: "short", year: "numeric", month: "short", day: "numeric"
    });
    var timeFormat;
    try {
      timeFormat = new Intl.DateTimeFormat("en", {
        hour: "2-digit", minute: "2-digit", hourCycle: "h23", timeZoneName: "shortOffset"
      });
    } catch (error) {
      return;
    }

    function part(parts, type) {
      return parts.find(function (entry) { return entry.type === type; }).value;
    }

    function endpoint(date) {
      var parts = timeFormat.formatToParts(date);
      return {
        time: part(parts, "hour") + ":" + part(parts, "minute"),
        offset: part(parts, "timeZoneName").replace(/^GMT/, "UTC")
      };
    }

    function datedTime(date, time) {
      return dateFormat.format(date) + ", " + time;
    }

    schedules.forEach(function (schedule) {
      var startTime = schedule.querySelector("[data-match-start]");
      var endTime = schedule.querySelector("[data-match-end]");
      var startsAt = new Date(startTime.getAttribute("datetime"));
      var endsAt = new Date(endTime.getAttribute("datetime"));
      if (isNaN(startsAt) || isNaN(endsAt)) {
        return;
      }

      var start = endpoint(startsAt);
      var end = endpoint(endsAt);
      if (!start.offset.startsWith("UTC") || !end.offset.startsWith("UTC")) {
        return;
      }
      var sameDate = startsAt.toDateString() === endsAt.toDateString();
      startTime.textContent = datedTime(startsAt, start.time);
      endTime.textContent = sameDate ? end.time : datedTime(endsAt, end.time);
      var startOffset = schedule.querySelector("[data-match-start-offset]");
      startOffset.textContent = "(" + start.offset + ")";
      startOffset.hidden = start.offset === end.offset;
      schedule.querySelector("[data-match-end-offset]").textContent = "(" + end.offset + ")";

      var row = schedule.closest(".compact-row");
      if (row) {
        var date = dateFormat.formatToParts(startsAt);
        row.querySelector(".datebox .d").textContent = part(date, "day");
        row.querySelector(".datebox .m").textContent = part(date, "month");
      }
    });

    deadlines.forEach(function (deadline) {
      var time = deadline.querySelector("time");
      var date = new Date(time.dateTime);
      if (isNaN(date)) {
        return;
      }
      var local = endpoint(date);
      if (local.offset.startsWith("UTC")) {
        time.textContent = datedTime(date, local.time);
        deadline.querySelector("small").textContent = "(" + local.offset + ")";
      }
    });
  }

  localizeMatchTimes(document.querySelectorAll("[data-match-schedule]"),
    document.querySelectorAll("[data-match-deadline]"));

  document.querySelectorAll(".upcoming-matches").forEach(function (group) {
    var matches = group.querySelectorAll("details[name='upcoming-matches']");
    matches.forEach(function (match) {
      match.addEventListener("toggle", function () {
        if (match.open) {
          matches.forEach(function (other) {
            if (other !== match) {
              other.open = false;
            }
          });
        }
      });
    });
  });

  function enablePlayerPreviews(links) {
    if (!links.length) {
      return;
    }

    var active;
    var timer;
    function hide() {
      clearTimeout(timer);
      if (active) {
        active.preview.hidden = true;
        active = null;
      }
    }

    function place() {
      if (!active) {
        return;
      }
      var anchor = active.link.getBoundingClientRect();
      if (!anchor.width || anchor.bottom < 0 || anchor.top > window.innerHeight) {
        hide();
        return;
      }
      var gap = 8;
      var above = anchor.top - active.preview.offsetHeight;
      var below = anchor.bottom;
      var top = below + active.preview.offsetHeight <= window.innerHeight - gap ? below : above;
      var right = window.innerWidth - active.preview.offsetWidth - gap;
      active.preview.style.top = Math.max(gap, top) + "px";
      active.preview.style.left = Math.max(gap, Math.min(anchor.left, right)) + "px";
    }

    function show(link, preview) {
      hide();
      active = { link: link, preview: preview };
      preview.hidden = false;
      place();
    }

    function scheduleHide() {
      clearTimeout(timer);
      if (!active || !active.link.matches(":focus-visible")) {
        timer = setTimeout(hide, 180);
      }
    }

    links.forEach(function (link) {
      var preview = link.nextElementSibling;
      link.addEventListener("pointerenter", function (event) {
        if (event.pointerType === "mouse") {
          clearTimeout(timer);
          timer = setTimeout(function () { show(link, preview); }, 160);
        }
      });
      link.addEventListener("pointerleave", scheduleHide);
      link.addEventListener("focus", function () {
        if (link.matches(":focus-visible")) {
          show(link, preview);
        }
      });
      link.addEventListener("blur", function () {
        if (active && active.link === link) {
          hide();
        }
      });
      preview.addEventListener("pointerenter", function () { clearTimeout(timer); });
      preview.addEventListener("pointerleave", scheduleHide);
    });

    document.addEventListener("keydown", function (event) {
      if (event.key === "Escape") {
        hide();
      }
    });
    document.addEventListener("toggle", function (event) {
      if (active && !event.target.open && event.target.contains(active.link)) {
        hide();
      }
    }, true);
    window.addEventListener("resize", place);
    window.addEventListener("scroll", place, { passive: true });
  }

  enablePlayerPreviews(document.querySelectorAll("[data-player-link]"));
})();
