/*
 * SlimeNews 원문 하이라이터.
 * 언론사 원문 페이지에 주입되어
 *  - 사용자가 선택한 문장을 인용문(exact) + 앞뒤 문맥(prefix/suffix)으로 바꿔 앱에 돌려주고 (capture)
 *  - 앱이 저장한 인용문 목록으로 페이지에 형광펜을 다시 칠한다 (sync).
 * 페이지 본문을 앱으로 보내지 않는다. 앱으로 가는 것은 사용자가 고른 문장과 그 앞뒤 32자뿐이다.
 */
(function () {
  if (window.__slime) return;

  var CONTEXT = 32;
  // 하이라이트 하나의 최대 글자 수 (Highlight.MAX_LENGTH 와 같은 값으로 유지)
  var MAX_QUOTE = 500;
  var COLORS = {
    YELLOW: ['rgba(255,201,40,0.42)', '#FFC928'],
    MINT: ['rgba(61,219,176,0.42)', '#3DDBB0'],
    PINK: ['rgba(255,126,176,0.42)', '#FF7EB0']
  };
  var SKIP = { SCRIPT: 1, STYLE: 1, NOSCRIPT: 1, TEXTAREA: 1, INPUT: 1, SELECT: 1, OPTION: 1 };

  // 메뉴를 누르는 순간 선택이 풀려도 쓸 수 있도록 마지막 선택을 기억한다
  var lastRange = null;
  document.addEventListener('selectionchange', function () {
    var s = window.getSelection();
    if (s && s.rangeCount && !s.isCollapsed) lastRange = s.getRangeAt(0).cloneRange();
  });

  function isSpace(c) { return c === ' ' || c === '\n' || c === '\t' || c === '\r' || c === ' ' || c === '\f'; }

  // 페이지의 보이는 글자를 공백을 하나로 접은 문자열(norm)로 만들고, 각 글자가 어느 텍스트 노드의 몇 번째 글자인지 기록
  function buildIndex() {
    var walker = document.createTreeWalker(document.body, NodeFilter.SHOW_TEXT, {
      acceptNode: function (n) {
        var p = n.parentNode;
        return p && !SKIP[p.nodeName] ? NodeFilter.FILTER_ACCEPT : NodeFilter.FILTER_REJECT;
      }
    });
    var parts = [], nodes = [], offs = [], prevSpace = true, n;
    while ((n = walker.nextNode())) {
      var d = n.data;
      for (var j = 0; j < d.length; j++) {
        var c = d.charAt(j);
        if (isSpace(c)) {
          if (prevSpace) continue;
          c = ' ';
          prevSpace = true;
        } else {
          prevSpace = false;
        }
        parts.push(c); nodes.push(n); offs.push(j);
      }
    }
    return { norm: parts.join(''), nodes: nodes, offs: offs };
  }

  function markIdOf(node) {
    var p = node.parentNode;
    while (p && p !== document.body) {
      if (p.nodeName === 'MARK' && p.hasAttribute('data-slime-id')) return p.getAttribute('data-slime-id');
      p = p.parentNode;
    }
    return null;
  }

  function trimSpan(norm, s, e) {
    while (s < e && norm.charAt(s) === ' ') s++;
    while (e > s && norm.charAt(e - 1) === ' ') e--;
    return [s, e];
  }

  // 색칠: [s, e) 구간을 텍스트 노드별로 잘라 <mark> 로 감싼다
  function paint(ix, s, e, id, color) {
    var c = COLORS[color] || COLORS.YELLOW;
    var segs = [], i = s;
    while (i < e) {
      var node = ix.nodes[i], a = ix.offs[i], b = a + 1;
      while (i + 1 < e && ix.nodes[i + 1] === node) { i++; b = ix.offs[i] + 1; }
      segs.push([node, a, b]);
      i++;
    }
    // 뒤에서부터 잘라야 앞쪽 구간의 offset 이 그대로 유지된다
    for (var k = segs.length - 1; k >= 0; k--) {
      var t = segs[k][0], from = segs[k][1], to = segs[k][2];
      if (!t.parentNode || !t.data.slice(from, to).trim()) continue;
      if (to < t.data.length) t.splitText(to);
      if (from > 0) t = t.splitText(from);
      var m = document.createElement('mark');
      m.setAttribute('data-slime-id', String(id));
      m.setAttribute('data-slime-color', String(color));
      m.style.cssText = 'background:' + c[0] + ' !important;color:inherit !important;padding:0 !important;' +
        'border-bottom:2px solid ' + c[1] + ' !important;border-radius:2px;';
      t.parentNode.insertBefore(m, t);
      m.appendChild(t);
    }
  }

  function unpaintAll() {
    var marks = document.querySelectorAll('mark[data-slime-id]');
    var parents = [];
    for (var i = 0; i < marks.length; i++) {
      var m = marks[i], p = m.parentNode;
      if (!p) continue;
      while (m.firstChild) p.insertBefore(m.firstChild, m);
      p.removeChild(m);
      parents.push(p);
    }
    for (var j = 0; j < parents.length; j++) parents[j].normalize();
  }

  function commonSuffix(a, b) {
    var n = 0;
    while (n < a.length && n < b.length && a.charAt(a.length - 1 - n) === b.charAt(b.length - 1 - n)) n++;
    return n;
  }

  function commonPrefix(a, b) {
    var n = 0;
    while (n < a.length && n < b.length && a.charAt(n) === b.charAt(n)) n++;
    return n;
  }

  function normalize(s) { return String(s || '').replace(/\s+/g, ' ').trim(); }

  // 인용문이 여러 번 나오면 앞뒤 문맥이 가장 잘 맞는 위치를 고른다
  function locate(ix, h) {
    var exact = normalize(h.text);
    if (!exact) return null;
    var prefix = normalize(h.prefix), suffix = normalize(h.suffix);
    var best = -1, bestScore = -1, from = 0;
    while (true) {
      var at = ix.norm.indexOf(exact, from);
      if (at < 0) break;
      var score = commonSuffix(ix.norm.slice(Math.max(0, at - prefix.length - 1), at).trim(), prefix) +
        commonPrefix(ix.norm.slice(at + exact.length, at + exact.length + suffix.length + 1).trim(), suffix);
      if (score > bestScore) { best = at; bestScore = score; }
      from = at + 1;
    }
    return best < 0 ? null : [best, best + exact.length];
  }

  function capture(color) {
    var sel = window.getSelection();
    var r = sel && sel.rangeCount && !sel.isCollapsed ? sel.getRangeAt(0) : lastRange;
    if (!r) return null;
    var ix = buildIndex();
    var s = -1, e = -1, lastNode = null, hit = false;
    for (var i = 0; i < ix.nodes.length; i++) {
      var node = ix.nodes[i];
      if (node !== lastNode) { lastNode = node; hit = r.intersectsNode(node); }
      if (!hit) continue;
      var o = ix.offs[i];
      if (r.comparePoint(node, o) === 0 && r.comparePoint(node, o + 1) === 0) {
        if (s < 0) s = i;
        e = i + 1;
      }
    }
    if (s < 0) return null;

    // 이미 칠한 형광펜과 겹치면 하나로 합친다
    var marks = {}, merged = [];
    for (var k = 0; k < ix.nodes.length; k++) {
      var id = markIdOf(ix.nodes[k]);
      if (id === null) continue;
      if (!marks[id]) marks[id] = [k, k + 1]; else marks[id][1] = k + 1;
    }
    for (var key in marks) {
      var m = marks[key];
      if (m[0] < e && s < m[1]) {
        s = Math.min(s, m[0]); e = Math.max(e, m[1]);
        if (key !== 'tmp') merged.push(Number(key));
      }
    }
    var span = trimSpan(ix.norm, s, e);
    s = span[0]; e = span[1];
    var text = ix.norm.slice(s, e);
    if (text.length < 2) return null;
    // 기사를 통째로 저장하지 않도록 하이라이트 하나는 MAX_QUOTE 자까지 (앱이 안내 문구를 띄운다)
    if (text.length > MAX_QUOTE) return { tooLong: true, length: text.length };

    var result = {
      text: text,
      prefix: ix.norm.slice(Math.max(0, s - CONTEXT), s).trim(),
      suffix: ix.norm.slice(e, e + CONTEXT).trim(),
      merged: merged
    };
    // 저장이 끝나 sync 가 다시 칠하기 전까지 바로 보이도록 임시로 칠해 둔다
    paint(ix, s, e, 'tmp', color);
    if (sel) sel.removeAllRanges();
    lastRange = null;
    return result;
  }

  // found 가 이미 그대로 칠해져 있고 다른 칠은 없는지
  function isPainted(found) {
    var marks = document.querySelectorAll('mark[data-slime-id]'), texts = {}, colors = {}, count = 0;
    for (var i = 0; i < marks.length; i++) {
      var id = marks[i].getAttribute('data-slime-id');
      if (!(id in texts)) { texts[id] = ''; colors[id] = marks[i].getAttribute('data-slime-color'); count++; }
      texts[id] += marks[i].textContent;
    }
    if (count !== found.length) return false;
    for (var j = 0; j < found.length; j++) {
      var h = found[j].h;
      // 공백만 있는 조각은 칠하지 않으므로 공백을 빼고 비교한다
      if (!(h.id in texts) || colors[h.id] !== h.color ||
        texts[h.id].replace(/\s+/g, '') !== String(h.text).replace(/\s+/g, '')) return false;
    }
    return true;
  }

  // 저장된 하이라이트 목록으로 다시 칠한다. 위치를 못 찾은 id 목록을 돌려준다.
  // 페이지를 불러오는 동안 여러 번 불린다. 달라진 것이 없으면 건드리지 않아야 고르던 글자의 선택이 풀리지 않는다
  function sync(list) {
    var found = [], missing = [];
    if (!document.body) return { missing: list.map(function (h) { return h.id; }) };
    var ix = buildIndex();
    for (var i = 0; i < list.length; i++) {
      var span = locate(ix, list[i]);
      if (span) found.push({ h: list[i], s: span[0], e: span[1] }); else missing.push(list[i].id);
    }
    if (isPainted(found)) return { missing: missing };
    if (document.querySelector('mark[data-slime-id]')) {
      // 칠을 지우면 텍스트 노드가 다시 합쳐지므로 색인도 새로 만든다. 글자는 그대로라 찾아 둔 위치는 계속 맞다
      unpaintAll();
      ix = buildIndex();
    }
    found.sort(function (a, b) { return b.s - a.s; });
    var limit = Infinity;
    for (var j = 0; j < found.length; j++) {
      var f = found[j];
      if (f.e > limit) continue; // 겹치는 경우 뒤쪽 것만
      paint(ix, f.s, f.e, f.h.id, f.h.color);
      limit = f.s;
    }
    return { missing: missing };
  }

  function focus(id) {
    var m = document.querySelector('mark[data-slime-id="' + id + '"]');
    if (!m) return false;
    m.scrollIntoView({ block: 'center', behavior: 'smooth' });
    var marks = document.querySelectorAll('mark[data-slime-id="' + id + '"]');
    for (var i = 0; i < marks.length; i++) {
      (function (el) {
        el.style.transition = 'outline-color 0.6s';
        el.style.outline = '3px solid rgba(255,140,0,0.9)';
        setTimeout(function () { el.style.outline = '3px solid rgba(255,140,0,0)'; }, 1200);
      })(marks[i]);
    }
    return true;
  }

  // 하이라이트가 화면 밖으로 밀려났으면 다시 가운데로 (위쪽 광고나 사진이 늦게 떠서 본문이 내려간 경우)
  function keepInView(id) {
    var m = document.querySelector('mark[data-slime-id="' + id + '"]');
    if (!m) return;
    var r = m.getBoundingClientRect();
    if (r.top < 0 || r.bottom > window.innerHeight) m.scrollIntoView({ block: 'center' });
  }

  // 화면 좌표(CSS px)에 있는 하이라이트: { id, top, bottom } (탭한 줄의 위치, CSS px). 없으면 null
  function markAt(x, y) {
    var el = document.elementFromPoint(x, y);
    while (el && el !== document.body) {
      if (el.nodeName === 'MARK' && el.hasAttribute('data-slime-id')) {
        var top = y, bottom = y;
        var rects = el.getClientRects();
        for (var i = 0; i < rects.length; i++) {
          if (y >= rects[i].top - 2 && y <= rects[i].bottom + 2) { top = rects[i].top; bottom = rects[i].bottom; break; }
        }
        return { id: Number(el.getAttribute('data-slime-id')), top: top, bottom: bottom };
      }
      el = el.parentNode;
    }
    return null;
  }

  window.__slime = { capture: capture, sync: sync, focus: focus, keepInView: keepInView, markAt: markAt };
})();
