// Graduate Program Finder: progressive enhancement only. Every page works without this file.
(function () {
  "use strict";

  function debounce(fn, ms) {
    var timer;
    return function () {
      var args = arguments, self = this;
      clearTimeout(timer);
      timer = setTimeout(function () { fn.apply(self, args); }, ms);
    };
  }

  // ---------------------------------------------------------------- word completion (trie on the server)
  function setupComplete(input) {
    var box = input.closest(".complete") || input.parentElement;
    box.classList.add("complete");
    var list = document.createElement("ul");
    list.className = "suggest";
    list.id = (input.id || "q") + "-suggest";
    list.setAttribute("role", "listbox");
    list.hidden = true;
    box.appendChild(list);
    input.setAttribute("role", "combobox");
    input.setAttribute("aria-autocomplete", "list");
    input.setAttribute("aria-controls", list.id);
    input.setAttribute("aria-expanded", "false");
    var items = [], active = -1, lastQuery = "";

    function close() {
      list.hidden = true;
      input.setAttribute("aria-expanded", "false");
      active = -1;
    }

    function choose(index) {
      if (index < 0 || index >= items.length) return;
      var item = items[index];
      if (item.recent && input.form) {
        input.value = item.query;
        close();
        input.form.submit();
        return;
      }
      input.value = item.query + " ";
      close();
      input.focus();
    }

    var recent = [];
    try { recent = JSON.parse(input.dataset.recent || "[]"); } catch (e) { recent = []; }
    function showRecent() {
      if (input.value.trim() !== "" || !recent.length) return;
      render(recent.map(function (q) { return { word: q, query: q, count: 0, recent: true }; }));
    }

    function render(data) {
      items = data;
      list.innerHTML = "";
      if (!data.length) { close(); return; }
      var typed = input.value.split(" ").pop().toLowerCase();
      data.forEach(function (item, i) {
        var li = document.createElement("li");
        li.setAttribute("role", "option");
        li.id = list.id + "-" + i;
        var word = document.createElement("span");
        var note = document.createElement("small");
        if (item.recent) {
          li.className = "recent";
          word.textContent = item.query;
          note.textContent = "recent search";
        } else if (item.fix) {
          li.className = "fix";
          word.appendChild(document.createTextNode("Did you mean "));
          var fixed = document.createElement("b");
          fixed.textContent = item.query;
          word.appendChild(fixed);
          note.textContent = "spelling";
        } else {
          var bold = document.createElement("b");
          bold.textContent = item.word.slice(0, typed.length);
          word.appendChild(bold);
          word.appendChild(document.createTextNode(item.word.slice(typed.length)));
          note.textContent = item.together
            ? "“" + item.query + "” " + item.together + "× in program pages"
            : item.count + "× in program pages";
        }
        li.appendChild(word);
        li.appendChild(note);
        li.addEventListener("mousedown", function (e) { e.preventDefault(); choose(i); });
        list.appendChild(li);
      });
      list.hidden = false;
      input.setAttribute("aria-expanded", "true");
      active = -1;
    }

    var fetchSuggestions = debounce(function () {
      var value = input.value;
      var last = value.split(" ").pop();
      if (value.trim() === "") { close(); showRecent(); return; }
      if (value === lastQuery) return;
      lastQuery = value;
      fetch(input.dataset.complete + "?q=" + encodeURIComponent(value), { credentials: "same-origin" })
        .then(function (r) { return r.ok ? r.json() : []; })
        .then(function (data) { if (input.value === value) render(data); })
        .catch(function () { close(); });
    }, 120);

    input.addEventListener("input", function () { lastQuery = ""; fetchSuggestions(); });
    input.addEventListener("focus", showRecent);
    input.addEventListener("blur", function () { setTimeout(close, 120); });
    input.addEventListener("keydown", function (e) {
      if (list.hidden) return;
      if (e.key === "ArrowDown" || e.key === "ArrowUp") {
        e.preventDefault();
        active = (active + (e.key === "ArrowDown" ? 1 : -1) + items.length) % items.length;
        Array.prototype.forEach.call(list.children, function (li, i) {
          li.setAttribute("aria-selected", i === active ? "true" : "false");
        });
        input.setAttribute("aria-activedescendant", list.id + "-" + active);
      } else if (e.key === "Enter" && active >= 0) {
        e.preventDefault();
        choose(active);
      } else if (e.key === "Escape") {
        close();
      } else if (e.key === "Tab" && items.length) {
        e.preventDefault();
        choose(active >= 0 ? active : 0);
      }
    });
  }

  // ---------------------------------------------------------------- inline validation (same regexes as the server)
  function fieldOf(el) { return el.closest(".field"); }

  function show(el, message) {
    var field = fieldOf(el);
    var slot = document.getElementById("e-" + el.name);
    if (!field || !slot) return;
    slot.textContent = message || "";
    field.classList.toggle("invalid", !!message);
    field.classList.toggle("valid", !message && el.value.trim() !== "");
    if (message) el.setAttribute("aria-invalid", "true"); else el.removeAttribute("aria-invalid");
  }

  function validate(el) {
    var body = new URLSearchParams();
    body.set("field", el.dataset.validate);
    body.set("value", el.value);
    body.set("csrf", csrfOf(el));
    return fetch("/api/validate", {
      method: "POST",
      credentials: "same-origin",
      headers: { "Content-Type": "application/x-www-form-urlencoded" },
      body: body.toString()
    }).then(function (r) { return r.ok ? r.json() : null; })
      .then(function (result) { if (result) show(el, result.message); })
      .catch(function () { /* offline: the server checks again on submit */ });
  }

  function setupValidation(el) {
    var touched = false;
    var later = debounce(function () { validate(el); }, 250);
    el.addEventListener("blur", function () {
      if (el.value.trim() === "" && !el.required && el.dataset.validate !== "startTerm") { show(el, ""); return; }
      touched = true;
      validate(el);
    });
    el.addEventListener("input", function () { if (touched) later(); });
    el.addEventListener("change", function () { if (el.tagName === "SELECT") { touched = true; validate(el); } });
  }

  function setupMatch(el) {
    var other = document.querySelector("[name='" + el.dataset.match + "']");
    function check() {
      if (!el.value) { show(el, ""); return; }
      show(el, other && other.value !== el.value ? "The two passwords do not match." : "");
    }
    el.addEventListener("blur", check);
    el.addEventListener("input", function () { if (fieldOf(el).classList.contains("invalid")) check(); });
  }

  function setupCounter(area) {
    var min = parseInt(area.dataset.counter, 10) || 0;
    var out = area.parentElement.querySelector(".counter");
    function update() {
      var n = area.value.trim().length;
      out.textContent = n < min ? (min - n) + " more characters needed" : n + " / " + (area.maxLength || 2000);
    }
    area.addEventListener("input", update);
    update();
  }

  function csrfOf(el) {
    var form = el.form || el.closest("form") || document;
    var input = form.querySelector("input[name='csrf']") || document.querySelector("input[name='csrf']");
    return input ? input.value : "";
  }

  // ---------------------------------------------------------------- spelling in the statement (trie + AVL on the server)
  function setupSpell(area) {
    var wrap = document.createElement("div");
    wrap.className = "spellwrap";
    area.parentNode.insertBefore(wrap, area);
    var backdrop = document.createElement("div");
    backdrop.className = "spell-backdrop";
    backdrop.setAttribute("aria-hidden", "true");
    wrap.appendChild(backdrop);
    wrap.appendChild(area);
    var note = document.getElementById(area.id.replace(/^f-/, "e-") + "-spell");
    var topicLine = document.getElementById(area.id.replace(/^f-/, "e-") + "-topics");
    var issues = [], lastText = null;

    function paint() {
      backdrop.textContent = "";
      var text = area.value, at = 0;
      issues.forEach(function (issue) {
        if (text.slice(issue.start, issue.end) !== issue.word) return;
        backdrop.appendChild(document.createTextNode(text.slice(at, issue.start)));
        var mark = document.createElement("mark");
        mark.className = "misspelt";
        mark.textContent = issue.word;
        backdrop.appendChild(mark);
        at = issue.end;
      });
      backdrop.appendChild(document.createTextNode(text.slice(at) + "\n"));
      // Grow with the text so neither layer scrolls and the underlines stay under their words.
      area.style.height = "auto";
      area.style.height = (area.scrollHeight + 2) + "px";
      backdrop.scrollTop = area.scrollTop;
    }

    function replace(issue, word) {
      if (area.value.slice(issue.start, issue.end) !== issue.word) return;
      var shift = word.length - issue.word.length;
      area.value = area.value.slice(0, issue.start) + word + area.value.slice(issue.end);
      issues = issues.filter(function (other) { return other !== issue; });
      issues.forEach(function (other) {
        if (other.start > issue.start) { other.start += shift; other.end += shift; }
      });
      area.focus();
      area.setSelectionRange(issue.start + word.length, issue.start + word.length);
      area.dispatchEvent(new Event("input", { bubbles: true }));
    }

    function render() {
      paint();
      if (!note) return;
      note.textContent = "";
      var live = issues.filter(function (issue) { return area.value.slice(issue.start, issue.end) === issue.word; });
      note.hidden = !live.length;
      if (!live.length) return;
      var label = document.createElement("span");
      label.className = "muted small";
      label.textContent = live.length === 1 ? "Check this spelling:" : "Check these spellings:";
      note.appendChild(label);
      live.forEach(function (issue) {
        issue.suggestions.slice(0, 1).forEach(function (word) {
          var chip = document.createElement("button");
          chip.type = "button";
          chip.className = "chip soft small fixchip";
          var wrong = document.createElement("s");
          wrong.textContent = issue.word;
          chip.appendChild(wrong);
          chip.appendChild(document.createTextNode(" \u2192 "));
          var right = document.createElement("b");
          right.textContent = word;
          chip.appendChild(right);
          chip.title = "Replace \u201c" + issue.word + "\u201d with \u201c" + word + "\u201d";
          chip.addEventListener("click", function () { replace(issue, word); });
          note.appendChild(chip);
        });
      });
    }

    // "You mention 2 of this program's 6 main topics (data, statistics). Not yet: linguistics."
    function renderTopics(topics, text) {
      if (!topicLine || !topics) return;
      var all = topics.mentioned.concat(topics.missing);
      topicLine.textContent = "";
      function bold(words) {
        var b = document.createElement("b");
        b.textContent = words.join(", ");
        return b;
      }
      if (!text.trim()) {
        topicLine.appendChild(document.createTextNode("This program's main topics: "));
        topicLine.appendChild(bold(all));
        topicLine.appendChild(document.createTextNode("."));
      } else if (!topics.mentioned.length) {
        topicLine.appendChild(document.createTextNode("None of this program's main topics yet: " + all.join(", ") + "."));
      } else {
        topicLine.appendChild(document.createTextNode("You mention " + topics.mentioned.length + " of this program's "
          + all.length + " main topics ("));
        topicLine.appendChild(bold(topics.mentioned));
        topicLine.appendChild(document.createTextNode(")." + (topics.missing.length
          ? " Not yet: " + topics.missing.join(", ") + "." : "")));
      }
    }

    var check = debounce(function () {
      var text = area.value;
      if (text === lastText) return;
      lastText = text;
      if (text.trim().length < 3 && !topicLine) { issues = []; render(); return; }
      var body = new URLSearchParams();
      body.set("text", text);
      body.set("csrf", csrfOf(area));
      if (area.dataset.program) body.set("program", area.dataset.program);
      fetch(area.dataset.spell, {
        method: "POST",
        credentials: "same-origin",
        headers: { "Content-Type": "application/x-www-form-urlencoded" },
        body: body.toString()
      }).then(function (r) { return r.ok ? r.json() : null; })
        .then(function (result) {
          if (!result || area.value !== text) return;
          issues = text.trim().length < 3 ? [] : result.issues;
          render();
          renderTopics(result.topics, text);
        })
        .catch(function () { /* spelling help is optional */ });
    }, 350);

    area.addEventListener("input", function () { paint(); check(); });
    area.addEventListener("scroll", function () { backdrop.scrollTop = area.scrollTop; });
    check();
  }

  // ---------------------------------------------------------------- advisor: crawl progress
  function setupCrawl(box) {
    if (box.dataset.running !== "true") return;
    var state = box.querySelector(".crawl-state");
    var log = box.querySelector(".crawl-log");
    var timer = setInterval(function () {
      fetch(box.dataset.crawlStatus, { credentials: "same-origin" })
        .then(function (r) { return r.ok ? r.json() : null; })
        .then(function (s) {
          if (!s) return;
          log.textContent = s.log.join("\n");
          log.scrollTop = log.scrollHeight;
          state.textContent = s.running ? "Running: " + s.current : "Done. " + s.result;
          if (!s.running) {
            clearInterval(timer);
            setTimeout(function () { window.location.reload(); }, 1500);
          }
        })
        .catch(function () { /* keep polling */ });
    }, 1500);
  }

  // ---------------------------------------------------------------- ranking dashboard
  function setupRankingActions(button) {
    button.addEventListener("click", function () {
      var action = button.dataset.rankingAction;
      if (action !== "expand" && action !== "collapse") return;
      document.querySelectorAll(".results details.rankwhy").forEach(function (detail) {
        detail.open = action === "expand";
      });
    });
  }

  // ---------------------------------------------------------------- side-by-side compare tray
  // Picks are kept in sessionStorage, so an alumnus can tick programs on several result pages or
  // searches and compare them together. Without this script the boxes on one page still submit.
  function setupCompare(form) {
    var KEY = "finder.comparePicks";
    var max = parseInt(form.dataset.max, 10) || 4;
    var tray = form.querySelector(".traypicks");
    var text = form.querySelector(".traytext");
    var button = form.querySelector("button[type=submit]");
    var boxes = Array.prototype.slice.call(document.querySelectorAll("input[form=compareform][name=cmp]"));
    var picks;
    try { picks = JSON.parse(sessionStorage.getItem(KEY) || "[]"); } catch (e) { picks = []; }
    if (!Array.isArray(picks)) picks = [];
    // When a comparison is open under the tray, the tray shows exactly what it compares
    // (after "Remove" or a shared link), not older picks.
    var panel = document.getElementById("compare");
    if (panel && panel.dataset.picks) {
      try {
        var shown = JSON.parse(panel.dataset.picks);
        if (Array.isArray(shown) && shown.length) picks = shown;
      } catch (e) { /* keep the stored picks */ }
    }

    function save() {
      try { sessionStorage.setItem(KEY, JSON.stringify(picks)); } catch (e) { /* private mode */ }
    }
    function has(id) { return picks.some(function (p) { return p.id === id; }); }
    function render() {
      tray.textContent = "";
      form.querySelectorAll("input[data-carried]").forEach(function (el) { el.remove(); });
      picks.forEach(function (p) {
        var chip = document.createElement("span");
        chip.className = "chip soft";
        chip.textContent = p.name.length > 50 ? p.name.slice(0, 48) + "…" : p.name;
        chip.title = p.name;
        var remove = document.createElement("button");
        remove.type = "button";
        remove.textContent = "×";
        remove.setAttribute("aria-label", "Remove " + p.name + " from the comparison");
        remove.addEventListener("click", function () {
          picks = picks.filter(function (q) { return q.id !== p.id; });
          save(); sync(); render();
        });
        chip.appendChild(remove);
        tray.appendChild(chip);
        // A pick from another page has no box here: carry it in a hidden field.
        if (!boxes.some(function (b) { return b.value === p.id; })) {
          var hidden = document.createElement("input");
          hidden.type = "hidden"; hidden.name = "cmp"; hidden.value = p.id;
          hidden.setAttribute("data-carried", "");
          form.appendChild(hidden);
        }
      });
      var n = picks.length;
      text.textContent = n === 0 ? "Tick Compare on 2 to " + max + " programs to see them side by side."
        : n === 1 ? "Pick at least one more program." : n + " programs picked.";
      text.classList.remove("traynote");
      button.disabled = n < 2;
      form.classList.toggle("active", n > 0);
    }
    function sync() {
      boxes.forEach(function (b) { b.checked = has(b.value); });
    }
    boxes.forEach(function (box) {
      box.addEventListener("change", function () {
        if (box.checked && !has(box.value)) {
          if (picks.length >= max) {
            box.checked = false;
            text.textContent = "You can compare at most " + max + " programs. Remove one first.";
            text.classList.add("traynote");
            return;
          }
          picks.push({ id: box.value, name: box.dataset.name || box.value });
        } else if (!box.checked) {
          picks = picks.filter(function (p) { return p.id !== box.value; });
        }
        save(); render();
      });
    });
    save(); sync(); render();
  }

  document.addEventListener("DOMContentLoaded", function () {
    document.querySelectorAll("[data-ranking-action]").forEach(setupRankingActions);
    document.querySelectorAll("input[data-complete]").forEach(setupComplete);
    document.querySelectorAll("[data-validate]").forEach(setupValidation);
    document.querySelectorAll("[data-match]").forEach(setupMatch);
    document.querySelectorAll("textarea[data-counter]").forEach(setupCounter);
    document.querySelectorAll("textarea[data-spell]").forEach(setupSpell);
    document.querySelectorAll("[data-crawl-status]").forEach(setupCrawl);
    document.querySelectorAll("form#compareform").forEach(setupCompare);
    document.querySelectorAll("form[data-confirm]").forEach(function (form) {
      form.addEventListener("submit", function (e) {
        if (!window.confirm(form.dataset.confirm)) e.preventDefault();
      });
    });
  });
})();
