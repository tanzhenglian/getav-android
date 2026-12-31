// Installed in the detail playback WebView to skip pre-roll ads safely and locate the real film stream.
(() => {
  const widget = "media-player, [data-media-player], .vds-video-layout, .plyr, .video-js, #player, [data-player], .jwplayer";
  const unwanted = 'a[href], .thumbnail, [class*="preview"], [class*="trailer"], .advertisement, [class*="ad-"], [id*="ad-"]';
  const prepared = new WeakSet();
  const slots = new WeakMap();
  const prefix = "missav-film-frame:";
  const area = node => node.clientWidth * node.clientHeight;
  const mediaURL = value => {
    if (!value) return "";
    try {
      const u = new URL(value, document.baseURI);
      if (!/^https?:$/.test(u.protocol) || u.username || u.password ||
          /(?:^|[/.\-_])(preview|trailer|thumbnail|ads?|preroll|vast|banner|promo)(?:[/.\-_]|$)/i.test(u.pathname) ||
          /(?:doubleclick|googlesyndication|exoclick|juicyads|trafficjunky|camsk5|stripchat|chaturbate)/i.test(u.hostname)) {
        return "";
      }
      return u.href;
    } catch { return ""; }
  };

  if (window !== window.top) {
    window.addEventListener("message", e => {
      if (e.source === window.parent && typeof e.data === "string" && e.data.startsWith(prefix)) {
        window.webkit?.messageHandlers?.filmFrame?.postMessage(e.data.slice(prefix.length));
      }
    });
  }

  function mute(el) {
    if (window.__getavAllowAudio) return;
    if (el instanceof HTMLMediaElement) {
      if (!el.muted) el.muted = true;
      if (el instanceof HTMLVideoElement && !el.playsInline) el.playsInline = true;
    }
  }
  for (const event of ["loadstart", "play", "playing", "volumechange"]) {
    document.addEventListener(event, e => mute(e.target), true);
  }

  function detectAndHandleAd() {
    const visibleEl = el => el && !!(el.offsetWidth || el.offsetHeight || el.getClientRects().length);
    const buttons = [...document.querySelectorAll("button, [role=button]")].filter(visibleEl);
    const skipBtn = buttons.find(b => /跳过广告|跳過廣告|skip ad/i.test((b.textContent || "").trim()));
    if (skipBtn && !skipBtn.disabled && skipBtn.getAttribute("aria-disabled") !== "true") {
      try { skipBtn.click(); } catch {}
      return true;
    }
    const waitSkip = buttons.find(b => /\d+\s*秒后可跳过|\d+\s*秒後可跳過|skip in \d+/i.test((b.textContent || "").trim()));
    if (waitSkip) return true;
    const adBadge = [...document.querySelectorAll("span, div, p")].some(el => {
      if (el.childElementCount > 1 || !visibleEl(el)) return false;
      const t = (el.textContent || "").trim();
      return /^广告\s*[•·]|^廣告\s*[•·]|^Ad\s*[•·]\s*\d+s/i.test(t);
    });
    return adBadge;
  }

  function subtitlePriority(track) {
    const u = (track.url || "").toLowerCase();
    const lang = (track.lang || "").toLowerCase();
    const label = (track.label || "").toLowerCase();
    if (/\/refined\/zh\.vtt(?:\?|$)/.test(u) || label.includes("精校中字")) return 100;
    if (/\/refined\/zh[-_]?tw\.vtt(?:\?|$)/.test(u) || label.includes("精校繁中")) return 90;
    if (/\/refined\/[^/]+\.vtt(?:\?|$)/.test(u) || label.includes("精校")) return 80;
    if (/\/zh\.vtt(?:\?|$)/.test(u) || lang === "zh" || lang === "zh-cn" || lang === "zh-hans") return 60;
    if (/\/zh[-_]?tw\.vtt(?:\?|$)/.test(u) || lang === "zh-hant" || lang === "zh-tw") return 50;
    return 10;
  }

  function normalizeSubUrl(raw, rootRelative = true) {
    if (!raw || typeof raw !== "string") return "";
    const cleaned = raw.trim().replace(/\\\//g, "/").replace(/\\u0026/gi, "&").replace(/\\u002f/gi, "/");
    if (!cleaned) return "";
    if (!rootRelative || /^https?:\/\//i.test(cleaned) || cleaned.startsWith("/")) return cleaned;
    return "/" + cleaned;
  }

  function collectSubtitles(main, fiberMovie) {
    const byUrl = new Map();
    const addTrack = (rawUrl, label, lang, rootRelative = true) => {
      const u = mediaURL(normalizeSubUrl(rawUrl, rootRelative));
      if (!u) return;
      const lower = u.toLowerCase();
      const detectedLang = lang || (/\/zh[-_]?tw\.vtt/.test(lower) ? "zh-Hant" : /\/zh\.vtt/.test(lower) ? "zh" : "und");
      const detectedLabel = /\/refined\/zh\.vtt/.test(lower)
        ? "AI 精校中字"
        : /\/refined\/zh[-_]?tw\.vtt/.test(lower)
          ? "AI 精校繁中"
          : (label || (detectedLang.startsWith("zh") ? "中文字幕" : "字幕"));
      if (!byUrl.has(u)) {
        byUrl.set(u, {url: u, label: detectedLabel, lang: detectedLang});
      }
    };
    const ingestSubtitleObjects = list => {
      if (!Array.isArray(list)) return;
      for (const s of list) {
        if (!s || typeof s !== "object") continue;
        const candidate = s.filePath || s.path || s.url || s.src || "";
        if (candidate) {
          const lang = String(s.language || s.lang || "").trim();
          const isRefined = String(s.source || "").toLowerCase() === "refined";
          const lbl = isRefined && /^zh[-_]?tw|^zh[-_]?hant/i.test(lang)
            ? "AI 精校繁中"
            : isRefined && /^zh/i.test(lang)
              ? "AI 精校中字"
              : String(s.label || "");
          addTrack(candidate, lbl, lang, true);
        }
      }
    };
    const resolvedFiber = fiberMovie || findFiberMovie(main);
    ingestSubtitleObjects(resolvedFiber?.subtitles);
    ingestSubtitleObjects(parseScriptJsonArray("subtitles"));
    for (const t of document.querySelectorAll("track[src]")) {
      addTrack(t.getAttribute("src"), t.label || t.getAttribute("label") || "", t.srclang || t.getAttribute("srclang") || "", false);
    }
    for (const e of performance.getEntriesByType("resource")) {
      if (/\.vtt(?:\?|$)/i.test(e.name)) {
        addTrack(e.name, "", "");
      }
    }
    try {
      const scriptText = [...document.querySelectorAll("script")]
        .map(s => s.textContent || "")
        .join("\n")
        .replace(/\\\//g, "/")
        .replace(/\\u0026/gi, "&")
        .replace(/\\u002f/gi, "/");
      const vttMatches = scriptText.match(/https?:\/\/[^"'\\\s]+\.vtt(?:\?[^"'\\\s]*)?/gi) || [];
      for (const raw of vttMatches) {
        addTrack(raw, "", "");
      }
      const relVttRe = /["'](\/[^"'\\\s]+\.vtt(?:\?[^"'\\\s]*)?)["']/gi;
      let relMatch;
      while ((relMatch = relVttRe.exec(scriptText)) !== null) {
        addTrack(relMatch[1], "", "");
      }
    } catch {}
    return [...byUrl.values()]
      .sort((a, b) => subtitlePriority(b) - subtitlePriority(a))
      .slice(0, 8);
  }

  function buildSubDiag(main, fiberMovie) {
    try {
      const f = fiberMovie || findFiberMovie(main);
      const arr = parseScriptJsonArray("subtitles");
      const tracks = document.querySelectorAll("track").length;
      const fSubs = Array.isArray(f?.subtitles) ? f.subtitles : [];
      const first = fSubs[0] || arr[0] || null;
      const rawPath = first && typeof first === "object"
        ? String(first.filePath || first.path || first.url || first.src || "")
        : "";
      const pathKind = !rawPath ? "none" : rawPath.split("?")[0].slice(0, 48);
      return `fiber=${fSubs.length} arr=${arr.length} track=${tracks} path=${pathKind}`;
    } catch {
      return "";
    }
  }

  function findFiberMovie(anchorEl) {
    const startNodes = [anchorEl, document.querySelector(widget), document.querySelector("video")].filter(Boolean);
    for (const node of startNodes) {
      try {
        const fk = Object.keys(node).find(k => k.indexOf("__reactFiber") === 0);
        if (!fk) continue;
        let cur = node[fk];
        for (let i = 0; i < 45 && cur; i++, cur = cur.return) {
          const m = cur.memoizedProps?.movie;
          if (m && typeof m === "object" && (Array.isArray(m.videoSources) || Array.isArray(m.subtitles))) {
            return m;
          }
        }
      } catch {}
    }
    return null;
  }

  function extractJsonArrayAt(text, openBracketIndex, rscEscaped) {
    let depth = 0;
    let inString = false;
    let escaped = false;
    let jsonEscaped = false;
    for (let i = openBracketIndex; i < text.length; i++) {
      const ch = text[i];
      if (rscEscaped) {
        if (inString) {
          if (text.startsWith("\\\\", i)) {
            jsonEscaped = !jsonEscaped;
            i += 1;
            continue;
          }
          if (text.startsWith('\\"', i)) {
            if (jsonEscaped) {
              jsonEscaped = false;
            } else {
              inString = false;
            }
            i += 1;
            continue;
          }
          if (ch === '"') return null;
          jsonEscaped = false;
          continue;
        }
        if (text.startsWith('\\"', i)) {
          inString = true;
          jsonEscaped = false;
          i += 1;
          continue;
        }
        if (ch === '"') return null;
        if (ch === "[") {
          depth++;
        } else if (ch === "]") {
          depth--;
          if (depth === 0) return text.slice(openBracketIndex, i + 1);
        }
        continue;
      }
      if (inString) {
        if (escaped) {
          escaped = false;
        } else if (ch === "\\") {
          escaped = true;
        } else if (ch === '"') {
          inString = false;
        }
        continue;
      }
      if (ch === '"') {
        inString = true;
      } else if (ch === "[") {
        depth++;
      } else if (ch === "]") {
        depth--;
        if (depth === 0) return text.slice(openBracketIndex, i + 1);
      }
    }
    return null;
  }

  function parseScriptJsonArray(key) {
    const escapedKey = `\\"${key}\\"`;
    const rawKey = `"${key}"`;
    const findArrayStartAfterKey = (content, afterKeyIdx) => {
      let i = afterKeyIdx;
      while (i < content.length && /\s/.test(content[i])) i++;
      if (content[i] !== ":") return -1;
      i++;
      while (i < content.length && /\s/.test(content[i])) i++;
      return content[i] === "[" ? i : -1;
    };
    for (const s of document.querySelectorAll("script")) {
      const content = s.textContent || "";
      if (!content.includes(key)) continue;
      let searchFrom = 0;
      while (searchFrom < content.length) {
        const escapedIdx = content.indexOf(escapedKey, searchFrom);
        if (escapedIdx < 0) break;
        const afterKey = escapedIdx + escapedKey.length;
        const start = findArrayStartAfterKey(content, afterKey);
        if (start >= 0) {
          const slice = extractJsonArrayAt(content, start, true);
          if (slice) {
            try {
              const decoded = JSON.parse('"' + slice + '"');
              const parsed = JSON.parse(decoded);
              if (Array.isArray(parsed) && parsed.length) return parsed;
            } catch {}
          }
        }
        searchFrom = afterKey;
      }
      searchFrom = 0;
      while (searchFrom < content.length) {
        const rawIdx = content.indexOf(rawKey, searchFrom);
        if (rawIdx < 0) break;
        const afterKey = rawIdx + rawKey.length;
        const start = findArrayStartAfterKey(content, afterKey);
        if (start >= 0) {
          const slice = extractJsonArrayAt(content, start, false);
          if (slice) {
            try {
              const parsed = JSON.parse(slice);
              if (Array.isArray(parsed) && parsed.length) return parsed;
            } catch {}
          }
        }
        searchFrom = afterKey;
      }
    }
    return [];
  }

  function parseVideoSourcesFromScripts() {
    return parseScriptJsonArray("videoSources");
  }

  function buildMasterFromVideoSources(fiberMovie) {
    const fiberSources = Array.isArray(fiberMovie?.videoSources) ? fiberMovie.videoSources : [];
    const sources = fiberSources.length ? fiberSources : parseVideoSourcesFromScripts();
    if (!sources.length) return null;

    const qualitySpec = {
      "4k": {height: 2160, width: 3840, bandwidth: 12000000, name: "4K"},
      "2160p": {height: 2160, width: 3840, bandwidth: 12000000, name: "2160p"},
      "1440p": {height: 1440, width: 2560, bandwidth: 8000000, name: "1440p"},
      "1080p": {height: 1080, width: 1920, bandwidth: 5500000, name: "1080p"},
      "720p": {height: 720, width: 1280, bandwidth: 2400000, name: "720p"},
      "480p": {height: 480, width: 854, bandwidth: 1100000, name: "480p"},
      "360p": {height: 360, width: 640, bandwidth: 650000, name: "360p"},
      "240p": {height: 240, width: 426, bandwidth: 380000, name: "240p"}
    };

    const sourceFamily = rawType => {
      const t = String(rawType || "").trim().toLowerCase();
      if (/cn|sub|中字|字幕/.test(t)) return "cn";
      if (/^(?:uc|u(?:$|[_-])|cracked)/.test(t) || /uc|cracked|無碼|无码/.test(t)) return "uc";
      return "raw";
    };
    const familyRank = (fam, maxHeight) => {
      if (fam === "uc") return 0;
      if (fam === "raw" && maxHeight >= 2160) return 1;
      if (fam === "raw") return 2;
      return 3;
    };

    // 默认优先无码（uc）-> 4K 原版 -> 原版 -> 中字（与 iOS 最新片源策略一致）
    const groups = new Map();
    for (const s of sources) {
      if (String(s?.source || "").toLowerCase() === "streamtape") continue;
      const u = mediaURL(s?.url);
      if (!u) continue;
      const rawType = String(s.type || "default").toLowerCase();
      const qMatch = rawType.match(/(?:^|[_-])(4k|2160p|1440p|1080p|720p|480p|360p|240p)$/);
      const qKey = qMatch ? qMatch[1] : "";
      const spec = qKey ? qualitySpec[qKey] : null;
      const fam = sourceFamily(rawType);
      const priority = Number(s.priority) || 0;
      if (!groups.has(fam)) {
        groups.set(fam, {fam, maxPriority: priority, maxHeight: spec?.height || 0, variants: new Map()});
      }
      const g = groups.get(fam);
      if (priority > g.maxPriority) g.maxPriority = priority;
      if ((spec?.height || 0) > g.maxHeight) g.maxHeight = spec.height;
      const dedupeKey = spec ? String(spec.height) : u;
      const existing = g.variants.get(dedupeKey);
      if (!existing || priority > existing.priority) {
        g.variants.set(dedupeKey, {
          url: u,
          priority,
          height: spec?.height || 0,
          width: spec?.width || 0,
          bandwidth: spec?.bandwidth || 1400000,
          name: spec?.name || "default"
        });
      }
    }
    if (!groups.size) return null;

    const bestGroup = [...groups.values()].sort((a, b) =>
      (familyRank(a.fam, a.maxHeight) - familyRank(b.fam, b.maxHeight)) ||
      (b.maxHeight - a.maxHeight) ||
      (b.maxPriority - a.maxPriority) ||
      (b.variants.size - a.variants.size)
    )[0];
    const variants = [...bestGroup.variants.values()].sort((a, b) => a.height - b.height);
    if (!variants.length) return null;

    const highest = variants[variants.length - 1];
    const origins = [...new Set(variants.map(v => new URL(v.url).origin))];
    if (variants.length === 1 || variants.every(v => v.height === 0)) {
      return {url: highest.url, masterPlaylist: null, origins, playlists: [highest.url]};
    }

    const lines = ["#EXTM3U", "#EXT-X-VERSION:3"];
    for (const v of variants) {
      if (v.height > 0 && v.width > 0) {
        lines.push(`#EXT-X-STREAM-INF:BANDWIDTH=${v.bandwidth},RESOLUTION=${v.width}x${v.height},NAME="${v.name}"`);
      } else {
        lines.push(`#EXT-X-STREAM-INF:BANDWIDTH=${v.bandwidth}`);
      }
      lines.push(v.url);
    }
    return {
      url: highest.url,
      masterPlaylist: lines.join("\n") + "\n",
      origins,
      playlists: variants.map(v => v.url)
    };
  }

  function pickManifest(records, direct, allowTiming) {
    const entries = records.filter(r => r && mediaURL(r.url));
    const matches = direct ? entries.filter(r => r.url === direct || r.requested === direct) : [];
    const exact = matches.find(r => r.body || r.typed) || matches[0];
    if (exact) return exact;
    const confirmed = entries.filter(r => r.body || r.typed);
    const pool = confirmed.length ? confirmed : allowTiming ? entries : [];
    const children = new Set(pool.flatMap(r => r.children || []));
    const aliases = new Set(pool.filter(r => r.requested !== r.url).map(r => r.requested));
    const roots = pool.filter(r => !children.has(r.url) && !children.has(r.requested) && !aliases.has(r.url));
    if (roots.length === 1) return roots[0];
    if (roots.length) {
      const named = roots.filter(r => /\/(?:master|playlist|index|multivariant)\.m3u8$/i.test(new URL(r.url).pathname));
      if (named.length >= 1) return named[named.length - 1];
      return roots[roots.length - 1];
    }
    return null;
  }

  window.missavFilm = {
    subtitles() {
      const main = document.querySelector("video");
      return collectSubtitles(main, findFiberMovie(main));
    },
    inspect(records, stage) {
    if (document.querySelector("#challenge-running, #challenge-stage") ||
        [...document.querySelectorAll('dialog[open], [role="dialog"][aria-modal="true"], .fixed.inset-0')]
          .some(el => el.getClientRects().length && /\b18\b|age verification|安全验证|安全驗證|verify you are human/i.test(el.textContent))) {
      return {kind: "gate"};
    }

    if (detectAndHandleAd()) {
      document.querySelectorAll("video,audio").forEach(mute);
      return {kind: "ad"};
    }

    const videos = [...document.querySelectorAll("video")].filter(v => !v.closest(unwanted));
    const main = videos.find(v => v.closest(widget)) || videos.sort((a, b) => area(b) - area(a))[0];

    // 优先从 React Fiber movie.videoSources 组装完整多清晰度主清单，避免只嗅探到 hls.js 首选的 240p 子流
    const fiberMovie = findFiberMovie(main);
    const structured = buildMasterFromVideoSources(fiberMovie);
    if (structured) {
      const subs = collectSubtitles(main, fiberMovie);
      return {
        kind: "media",
        url: structured.url,
        masterPlaylist: structured.masterPlaylist,
        page: location.href,
        userAgent: navigator.userAgent,
        policy: document.querySelector('meta[name="referrer"]')?.content || "strict-origin-when-cross-origin",
        cors: true,
        origins: structured.origins,
        playlists: structured.playlists,
        subtitles: subs,
        subDiag: subs.length ? "" : buildSubDiag(main, fiberMovie)
      };
    }

    if (!main) {
      const frame = [...document.querySelectorAll("iframe")].filter(f => !f.closest(unwanted) &&
        (f.closest(widget) || f.hasAttribute("allowfullscreen"))).sort((a, b) => area(b) - area(a))[0];
      if (frame?.contentWindow) {
        if (!slots.has(frame)) slots.set(frame, crypto.randomUUID());
        const slot = slots.get(frame);
        frame.contentWindow.postMessage(prefix + slot, "*");
        return {kind: "frame", slot};
      }
      if (!document.querySelector(widget) && window === window.top && !records.some(r => r.body)) return {kind: "missing"};
    }
    if (main?.mediaKeys || main?.webkitKeys) return {kind: "protected"};

    const direct = main && [
      main.currentSrc,
      ...[...main.querySelectorAll("source[src]")].filter(s => !s.type || main.canPlayType(s.type)).map(s => s.src),
      main.src
    ].map(mediaURL).find(Boolean);

    const observed = performance.getEntriesByType("resource").filter(e =>
      ["fetch", "xmlhttprequest", "video", "other"].includes(e.initiatorType) && !(e.responseStatus >= 400)
    );
    const requestedOrigins = new Set(observed.map(e => mediaURL(e.name)).filter(Boolean).map(u => new URL(u).origin));
    const candidates = Array.isArray(records) ? records.slice(0, 48) : [];
    const known = new Set(candidates.flatMap(r => [r.url, r.requested]));
    for (const e of observed) {
      const u = mediaURL(e.name);
      if (u && !known.has(u) && /\.m3u8$/i.test(new URL(u).pathname)) {
        known.add(u);
        candidates.push({url: u, requested: u, typed: false, body: false});
      }
    }
    const manifest = pickManifest(candidates, direct, !!main);
    const chosen = direct && direct !== manifest?.requested && direct !== manifest?.url ? null : manifest;
    if (chosen?.protected) return {kind: "protected"};

    const entry = chosen && (chosen.body || chosen.typed) ? mediaURL(chosen.requested) : "";
    const url = entry || chosen?.url || direct;
    if (url) {
      const playlists = new Set();
      const origins = new Set([new URL(url).origin]);
      if (chosen) {
        playlists.add(url);
        playlists.add(chosen.url);
        origins.add(new URL(chosen.url).origin);
        const related = [chosen];
        for (const r of related) {
          for (const o of r.mediaOrigins || []) if (requestedOrigins.has(o)) origins.add(o);
          for (const child of r.children || []) {
            if (playlists.has(child)) continue;
            playlists.add(child);
            const item = candidates.find(c => c.url === child || c.requested === child);
            if (item && !related.includes(item)) {
              related.push(item);
              playlists.add(item.url);
            }
          }
        }
      }
      for (const e of observed) {
        const u = mediaURL(e.name);
        if (u && /\.(?:m3u8|m4s|mp4|ts|aac|vtt)$/i.test(new URL(u).pathname)) origins.add(new URL(u).origin);
      }
      const subs = collectSubtitles(main, fiberMovie);
      return {
        kind: "media",
        url,
        page: location.href,
        userAgent: navigator.userAgent,
        policy: document.querySelector('meta[name="referrer"]')?.content || "strict-origin-when-cross-origin",
        cors: !!chosen || (main && main.crossOrigin !== null),
        origins: [...origins],
        playlists: [...playlists],
        subtitles: subs,
        subDiag: subs.length ? "" : buildSubDiag(main, fiberMovie)
      };
    }

    if (main && stage !== "passive") {
      document.querySelectorAll("video,audio").forEach(mute);
      main.preload = "metadata";
      if (stage === "prepare") return {kind: "prime"};
      if (!prepared.has(main)) {
        prepared.add(main);
        if (main.networkState === HTMLMediaElement.NETWORK_EMPTY && (main.src || main.querySelector("source[src]"))) main.load();
        main.play().catch(() => {});
      }
    }
    return {kind: "missing"};
  }};
})();
