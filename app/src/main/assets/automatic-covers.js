(() => {
    if (window.__mtubeAutomaticCovers || location.protocol !== 'https:' ||
        !['m.youtube.com', 'www.youtube.com', 'youtube.com', 'music.youtube.com'].includes(location.hostname)) return;
    window.__mtubeAutomaticCovers = true;

    const slots = 'ytm-thumbnail-cover,yt-thumbnail-view-model,ytm-thumbnail-view-model,ytd-thumbnail,' +
        '.video-thumbnail-container-large,.video-thumbnail-container-compact,.media-item-thumbnail-container';
    const links = 'a[href*="/watch?"],a[href*="/shorts/"]';
    const selector = 'img,' + slots + ',' + links;
    const visible = new Set();
    const attempts = new WeakMap();
    const inserted = new Map();
    let running = 0;
    let timer = 0;

    function videoId(link) {
        if (!link) return '';
        let url;
        try { url = new URL(link.getAttribute('href'), document.baseURI); } catch (_) { return ''; }
        if (url.origin !== location.origin) return '';
        const id = url.pathname === '/watch' ? url.searchParams.get('v') : url.pathname.split('/shorts/')[1];
        return /^[A-Za-z0-9_-]{11}$/.test(id || '') ? id : '';
    }

    function candidate(node) {
        if (!node.isConnected || node.hasAttribute('data-mtube-cover')) return null;
        const img = node.tagName === 'IMG' ? node : null;
        if (img) {
            const src = img.currentSrc || img.getAttribute('src') || '';
            if (img.naturalWidth > 4 && img.naturalHeight > 4 && !src.startsWith('data:')) return null;
            for (const source of [src, img.dataset.src, img.dataset.thumb, img.getAttribute('src')]) {
                const match = /^https:\/\/(?:i\d*\.ytimg\.com|img\.youtube\.com)\/(?:vi|vi_webp|vi_live|an_webp)\/([\w-]{11})\//i.exec(source || '');
                if (match) return { id: match[1], img };
            }
            if (!img.closest(slots)) return null;
        } else {
            if (node.querySelector('video,canvas,' + slots)) return null;
            const original = node.querySelector('img:not([data-mtube-cover])');
            if (original && original.getBoundingClientRect().width && original.getBoundingClientRect().height) return null;
            if (original) {
                const target = candidate(original);
                if (target) return { id: target.id, img: null };
                if (original.naturalWidth > 4) return null;
            }
            if (node.matches('a') && (node.closest(slots) || node.textContent.trim())) return null;
            if (node.clientWidth < 60 || node.clientHeight < 32 || getComputedStyle(node).backgroundImage !== 'none') return null;
        }
        const card = node.closest('ytm-video-with-context-renderer,ytm-compact-video-renderer,ytm-video-renderer,' +
            'ytd-rich-grid-media,yt-lockup-view-model,ytm-shorts-lockup-view-model');
        const id = videoId(node.closest(links) || node.querySelector(links) || (card && card.querySelector(links)));
        return id ? { id, img } : null;
    }

    function request(url) {
        return new Promise(resolve => {
            const image = new Image();
            image.referrerPolicy = 'no-referrer';
            const timeout = setTimeout(() => finish(false), 4000);
            function finish(ok) {
                clearTimeout(timeout);
                image.onload = image.onerror = null;
                if (!ok) image.removeAttribute('src');
                resolve(ok ? image : null);
            }
            image.onload = () => finish(image.naturalWidth > 4 && image.naturalHeight > 4);
            image.onerror = () => finish(false);
            image.src = url;
        });
    }

    async function recover(node, id) {
        const page = location.href;
        for (const host of ['i3.ytimg.com', 'i1.ytimg.com']) {
            const current = () => visible.has(node) && location.href === page && (candidate(node) || {}).id === id;
            if (!current()) return;
            const backup = await request('https://' + host + '/vi/' + id + '/hqdefault.jpg');
            if (!current()) return;
            if (!backup) continue;
            if (node.tagName === 'IMG') {
                // Keep the original node and all of YouTube's event handlers.
                if (node.parentElement.tagName === 'PICTURE') {
                    // A picture may reuse its sources on the next card. Keep those attributes intact.
                    node.style.setProperty('content', 'url("' + backup.src + '")');
                    inserted.set(node, { id, backup: null, css: node.style.content });
                    return;
                }
                node.removeAttribute('srcset');
                node.src = backup.src;
            } else {
                backup.alt = '';
                backup.style.cssText = 'width:100%;height:100%;object-fit:cover;pointer-events:none';
                backup.dataset.mtubeCover = '';
                node.prepend(backup);
                inserted.set(node, { id, backup });
            }
            return;
        }
    }

    function schedule() {
        if (!timer) timer = setTimeout(check, 150);
    }

    function check() {
        timer = 0;
        for (const [node, item] of inserted) {
            if (node.isConnected && (candidate(node) || {}).id === item.id) continue;
            if (item.backup) item.backup.remove();
            else if (node.style.content === item.css) node.style.removeProperty('content');
            inserted.delete(node);
        }
        let next = Infinity;
        const now = performance.now();
        for (const node of visible) {
            if (!node.isConnected) { visible.delete(node); continue; }
            const target = candidate(node);
            if (!target || inserted.has(node)) continue;
            let state = attempts.get(node);
            if (!state || state.id !== target.id) {
                state = { id: target.id, after: now + 3500, tried: false };
                attempts.set(node, state);
            }
            if (state.tried) continue;
            if (state.after > now) { next = Math.min(next, state.after - now); continue; }
            if (running >= 3) break;
            state.tried = true;
            running++;
            recover(node, state.id).finally(() => { running--; schedule(); });
        }
        if (Number.isFinite(next)) timer = setTimeout(check, Math.ceil(next));
    }

    const observer = new IntersectionObserver(entries => {
        for (const entry of entries) {
            if (entry.isIntersecting) visible.add(entry.target);
            else visible.delete(entry.target);
        }
        schedule();
    });
    function watch(root) {
        if (root.nodeType !== 1) return;
        if (root.matches(selector)) observer.observe(root);
        for (const child of root.querySelectorAll(selector)) observer.observe(child);
    }
    function unwatch(root) {
        if (root.nodeType !== 1 || root.isConnected) return;
        for (const node of [root, ...root.querySelectorAll(selector)]) {
            observer.unobserve(node);
            visible.delete(node);
        }
    }
    watch(document.documentElement);
    new MutationObserver(records => {
        for (const record of records) {
            for (const node of record.removedNodes) unwatch(node);
            for (const node of record.addedNodes) watch(node);
        }
        schedule();
    }).observe(document.documentElement, { childList: true, subtree: true, attributes: true,
        attributeFilter: ['src', 'srcset', 'href', 'data-src', 'data-thumb'] });
    document.addEventListener('error', schedule, true);
})();
