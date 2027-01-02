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

  function enableProposalSwap(panel) {
    var form = panel.querySelector("[data-swap-form]");
    if (!form) {
      return;
    }
    var first = form.elements.namedItem("playerA");
    var second = form.elements.namedItem("playerB");
    var instructions = panel.querySelector("[data-swap-instructions]");
    var dragged = null;
    var targets = [];

    function showSelection() {
      targets.forEach(function (button) {
        var id = button.dataset.swapPlayer;
        var selected = id === first.value || id === second.value;
        button.setAttribute("aria-pressed", String(selected));
        button.classList.toggle("selected", selected);
      });
    }

    function choosePair(a, b) {
      first.value = a;
      second.value = b;
      showSelection();
    }

    panel.querySelectorAll("span[data-swap-player]").forEach(function (chip) {
      var button = document.createElement("button");
      var id = chip.dataset.swapPlayer;
      button.type = "button";
      button.className = chip.className;
      button.classList.remove("locked");
      button.dataset.swapPlayer = id;
      button.setAttribute("aria-describedby", instructions.id);
      button.draggable = true;
      button.append(...chip.childNodes);
      chip.replaceWith(button);
      targets.push(button);

      button.addEventListener("click", function () {
        if (id === first.value) {
          choosePair(second.value, "");
        } else if (id === second.value) {
          choosePair(first.value, "");
        } else if (!first.value || second.value) {
          choosePair(id, "");
        } else {
          choosePair(first.value, id);
        }
      });
      button.addEventListener("dragstart", function (event) {
        dragged = id;
        event.dataTransfer.setData("text/plain", id);
        event.dataTransfer.effectAllowed = "move";
      });
      button.addEventListener("dragover", function (event) {
        if (dragged && dragged !== id) {
          event.preventDefault();
          event.dataTransfer.dropEffect = "move";
          button.classList.add("over");
        }
      });
      button.addEventListener("dragleave", function (event) {
        if (!button.contains(event.relatedTarget)) {
          button.classList.remove("over");
        }
      });
      button.addEventListener("drop", function (event) {
        if (dragged && dragged !== id) {
          event.preventDefault();
          button.classList.remove("over");
          choosePair(dragged, id);
        }
      });
      button.addEventListener("dragend", function () {
        dragged = null;
        targets.forEach(function (target) { target.classList.remove("over"); });
      });
    });
    first.addEventListener("change", showSelection);
    second.addEventListener("change", showSelection);
    instructions.hidden = false;
    showSelection();
  }

  document.querySelectorAll("[data-proposal-panel]").forEach(enableProposalSwap);

  // --- FEAT-004: proposal-panel fragment refresh ----------------------------
  // After a successful swap / regenerate / generate, ONLY the panel fragment
  // updates in place; without JS the forms submit normally and the page
  // reloads with fresh server numbers. The fragment includes server feedback.
  var pendingProposalPanels = new WeakSet();
  document.addEventListener("submit", function (event) {
    var form = event.target;
    if (!form.matches("form[data-panel-form]")) {
      return;
    }
    var panel = form.closest("[data-proposal-panel]");
    if (!panel || !window.fetch || !window.FormData) {
      return;
    }
    event.preventDefault();
    if (pendingProposalPanels.has(panel)) {
      return;
    }
    var data = new FormData(form);
    data.set("panelAjax", "1");
    var submitControls = panel.querySelectorAll('form[data-panel-form] [type="submit"]:enabled');
    pendingProposalPanels.add(panel);
    panel.setAttribute("aria-busy", "true");
    submitControls.forEach(function (control) { control.disabled = true; });
    fetch(form.action, { method: "POST", body: data })
      .then(function (response) {
        if (response.redirected) {
          window.location.href = response.url;
          return;
        }
        if (!response.ok) {
          window.location.reload();
          return;
        }
        return response.text().then(function (html) {
          var holder = document.createElement("div");
          holder.innerHTML = html;
          var freshPanel = holder.querySelector("[data-proposal-panel]");
          if (freshPanel) {
            panel.replaceWith(freshPanel);
            enableProposalSwap(freshPanel);
          } else {
            window.location.reload();
          }
        });
      })
      .catch(function () {
        window.location.reload(); // Do not retry a write with an unknown outcome.
      })
      .finally(function () {
        pendingProposalPanels.delete(panel);
        panel.removeAttribute("aria-busy");
        submitControls.forEach(function (control) { control.disabled = false; });
      });
  });

  // --- FEAT-004: the result chip board (Phase L) ----------------------------
  // Drag-and-drop AND click-select AND arrow-key zone moves over the SAME
  // native fields: every change writes back to the hidden multi-selects
  // (sideA/sideB) and the guest counters, so the submitted payload is
  // identical with and without JS (BV-145). The server stays the single
  // source of truth — validation errors always come from the server.
  document.querySelectorAll("form[data-result-board]").forEach(function (board) {
    var selected = null;

    function zones() {
      return Array.prototype.slice.call(board.querySelectorAll(".zone[data-zone]"));
    }

    function zoneOf(chip) {
      var zone = chip.closest(".zone[data-zone]");
      return zone ? zone.getAttribute("data-zone") : null;
    }

    function chipId(chip) {
      return chip.getAttribute("data-chip-id");
    }

    /** Writes the current DOM assignment back to the native selects. */
    function syncSelects() {
      var selects = {
        a: board.querySelector('select[data-side-select="a"]'),
        b: board.querySelector('select[data-side-select="b"]')
      };
      if (!selects.a || !selects.b) {
        return;
      }
      var assigned = { a: {}, b: {} };
      board.querySelectorAll(".pchip[data-chip-id]").forEach(function (chip) {
        var zone = zoneOf(chip);
        if (zone === "a" || zone === "b") {
          assigned[zone][chipId(chip)] = true;
        }
      });
      ["a", "b"].forEach(function (side) {
        Array.prototype.forEach.call(selects[side].options, function (option) {
          option.selected = !!assigned[side][option.value];
        });
      });
    }

    function moveChip(chip, zone) {
      if (!chip || !zone) {
        return;
      }
      var target = board.querySelector('.zone[data-zone="' + zone + '"] .chips');
      if (target) {
        var wasFocused = document.activeElement === chip;
        target.appendChild(chip);
        if (wasFocused) {
          chip.focus({ preventScroll: true });
        }
        syncSelects();
      }
    }

    function pick(chip) {
      if (selected === chip) {
        chip.classList.remove("selected");
        selected = null;
        return;
      }
      if (selected) {
        selected.classList.remove("selected");
      }
      selected = chip;
      chip.classList.add("selected");
    }

    board.querySelectorAll(".zone .pchip[data-chip-id]").forEach(bindChip);

    zones().forEach(function (zone) {
      var dropZone = zone.getAttribute("data-zone");
      zone.addEventListener("dragover", function (event) {
        event.preventDefault();
        zone.classList.add("over");
      });
      zone.addEventListener("dragleave", function () {
        zone.classList.remove("over");
      });
      zone.addEventListener("drop", function (event) {
        event.preventDefault();
        zone.classList.remove("over");
        moveChip(selected, dropZone);
      });
      zone.addEventListener("click", function (event) {
        if (event.target.closest(".pchip") || event.target.closest("label")
            || event.target.closest("button") || event.target.closest("input")
            || event.target.closest(".replace-row")) {
          return;
        }
        moveChip(selected, dropZone);
      });
    });

    // In-place replacement: the ⤨ button opens the replace-row; a teammate
    // button swaps the chips (the replaced player returns to the pool); the
    // guest button appends a dashed guest chip and +1s that side's counter.
    board.addEventListener("click", function (event) {
        var rep = event.target.closest(".rep");
        if (!rep) {
          return;
        }
        event.stopPropagation();
        var chip = rep.closest(".pchip[data-chip-id]");
        var zone = rep.closest(".zone[data-zone]");
        var side = zone ? zone.getAttribute("data-zone") : null;
        var row = zone ? zone.querySelector(".replace-row") : null;
        if (!row || !side || !chip) {
          return;
        }
        var title = row.querySelector("[data-replace-title]");
        var pattern = title ? title.getAttribute("data-replace-pattern") : null;
        if (title && pattern) {
          title.textContent = pattern.replace("{0}",
            chip.textContent.replace("⤨", "").trim());
        }
        var opening = row.hidden || row.__replaced !== chip;
        row.__replaced = chip;
        row.querySelectorAll("[data-replace-teammate]").forEach(function (button) {
          var candidate = findChip(button.getAttribute("data-replace-teammate"));
          button.hidden = candidate && zoneOf(candidate) !== "pool";
        });
        board.querySelectorAll(".replace-row").forEach(function (other) {
          if (other !== row) {
            other.hidden = true;
          }
        });
        row.hidden = !opening;
    });

    function findChip(id) {
      return board.querySelector('.zone .pchip[data-chip-id="' + id + '"]');
    }

    board.querySelectorAll("[data-replace-teammate]").forEach(function (button) {
      button.addEventListener("click", function () {
        var row = button.closest(".replace-row");
        var zone = button.closest(".zone[data-zone]");
        var replacedChip = row ? row.__replaced : null;
        var templates = board.querySelector("[data-chip-templates]");
        var id = button.getAttribute("data-replace-teammate");
        var candidate = findChip(id);
        var template = templates
          ? templates.querySelector('[data-chip-id="' + id + '"]')
          : null;
        if (!replacedChip || !template || (candidate && zoneOf(candidate) !== "pool")) {
          return;
        }
        var replacement = candidate || template.cloneNode(true);
        if (!candidate) {
          bindChip(replacement);
        }
        replacedChip.replaceWith(replacement);
        moveChip(replacedChip, "pool");
        syncSelects();
        if (row) {
          row.hidden = true;
        }
      });
    });

    board.querySelectorAll("[data-replace-guest]").forEach(function (button) {
      button.addEventListener("click", function () {
        var zone = button.closest(".zone[data-zone]");
        var counter = zone ? zone.querySelector("input[data-guests]") : null;
        var template = board.querySelector('[data-chip-template="guest"]');
        var row = button.closest(".replace-row");
        var replacedChip = row ? row.__replaced : null;
        if (!counter || !template || !replacedChip) {
          return;
        }
        replacedChip.replaceWith(template.cloneNode(true));
        moveChip(replacedChip, "pool");
        counter.value = Number(counter.value || 0) + 1;
        row.hidden = true;
      });
    });

    function bindChip(chip) {
      chip.setAttribute("draggable", "true");
      chip.addEventListener("click", function (event) {
        if (event.target.closest(".rep")) {
          return;
        }
        pick(chip);
      });
      chip.addEventListener("keydown", function (event) {
        if (event.target !== chip) {
          return;
        }
        if (event.key === "Enter" || event.key === " ") {
          event.preventDefault();
          pick(chip);
          return;
        }
        var order = ["pool", "a", "b"];
        var index = order.indexOf(zoneOf(chip));
        if (event.key === "ArrowRight" && index > -1 && index < order.length - 1) {
          event.preventDefault();
          moveChip(chip, order[index + 1]);
        }
        if (event.key === "ArrowLeft" && index > 0) {
          event.preventDefault();
          moveChip(chip, order[index - 1]);
        }
      });
      chip.addEventListener("dragstart", function (event) {
        if (selected && selected !== chip) {
          selected.classList.remove("selected");
        }
        selected = chip;
        chip.classList.add("selected");
        event.dataTransfer.setData("text/plain", chipId(chip));
        event.dataTransfer.effectAllowed = "move";
      });
      chip.addEventListener("dragend", function () {
        chip.classList.remove("selected");
        selected = null;
      });
    }

    syncSelects();
  });

  // --- FEAT-004: leaderboard season selector --------------------------------
  // Auto-submit on change is the JS enhancement; the Go button is the no-JS
  // path and stays.
  document.querySelectorAll("select[data-season-select]").forEach(function (selector) {
    selector.addEventListener("change", function () {
      if (selector.form) {
        selector.form.submit();
      }
    });
  });
})();
