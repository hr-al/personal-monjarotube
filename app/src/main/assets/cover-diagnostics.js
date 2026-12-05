((retry) => {
    if (location.protocol !== 'https:' ||
        !['m.youtube.com', 'www.youtube.com', 'youtube.com', 'music.youtube.com'].includes(location.hostname)) return null;

    const covers = [
        'ytm-thumbnail-cover', 'ytd-thumbnail', 'yt-thumbnail-view-model', 'ytm-thumbnail-view-model',
        '.ytThumbnailViewModelImage', '.video-thumbnail-container-large', '.video-thumbnail-container-compact',
        '.media-item-thumbnail-container'
    ].join(',');
    const cards = [
        'ytm-video-with-context-renderer', 'ytm-compact-video-renderer', 'ytm-video-renderer',
        'ytd-video-renderer', 'ytd-grid-video-renderer', 'ytd-rich-grid-media', 'yt-lockup-view-model',
        'ytm-reel-item-renderer', 'ytm-shorts-lockup-view-model', 'ytm-playlist-renderer'
    ].join(',');
    const videoLinks = 'a[href*="/watch?"],a[href*="/shorts/"],a[href*="/playlist?"]';
    const viewport = window.visualViewport;
    const left = viewport ? viewport.offsetLeft : 0;
    const top = viewport ? viewport.offsetTop : 0;
    const right = left + (viewport ? viewport.width : innerWidth);
    const bottom = top + (viewport ? viewport.height : innerHeight);
    const rows = new Map();
    const retryTargets = new Map();
    const stateOrder = ['empty', 'deferred', 'failed', 'pending', 'loaded'];

    function coverHost(src) {
        if (!src) return '';
        try {
            const url = new URL(src, document.baseURI);
            if (url.protocol === 'https:' && /^(i[0-9]*\.ytimg\.com|img\.youtube\.com)$/.test(url.hostname) &&
                /^\/(vi|vi_webp|vi_live|an_webp)\//.test(url.pathname)) return url.hostname;
        } catch (_) {}
        return '';
    }

    function visibleRect(element) {
        const rect = element.getBoundingClientRect();
        if (!rect.width || !rect.height || rect.bottom <= top || rect.right <= left ||
            rect.top >= bottom || rect.left >= right) return null;
        const style = getComputedStyle(element);
        return style.visibility === 'visible' && style.opacity !== '0' ? rect : null;
    }

    function outermost(element, selector) {
        let match = element.closest(selector);
        let parent = match && match.parentElement && match.parentElement.closest(selector);
        while (parent) {
            match = parent;
            parent = match.parentElement && match.parentElement.closest(selector);
        }
        return match;
    }

    function coverKey(element) {
        const card = outermost(element, cards);
        if (card) return card;
        const wrapper = outermost(element, covers);
        const anchor = (wrapper || element).closest(videoLinks);
        return anchor || wrapper || element;
    }

    function record(key, rect, status, host = '') {
        const previous = rows.get(key);
        if (!previous || stateOrder.indexOf(status) > stateOrder.indexOf(previous.status)) {
            rows.set(key, { top: rect.top, left: rect.left, status, host });
        }
    }

    // A card can remain visible after the page removes its image or the entire thumbnail slot.
    for (const card of document.querySelectorAll(cards)) {
        const rect = visibleRect(card);
        if (rect) record(coverKey(card), rect, 'empty');
    }
    for (const wrapper of document.querySelectorAll(covers)) {
        const rect = visibleRect(wrapper);
        if (rect) record(coverKey(wrapper), rect, 'empty');
    }
    for (const img of document.images) {
        const source = img.currentSrc || img.getAttribute('src') || '';
        const host = coverHost(source);
        const deferredHost = coverHost(img.getAttribute('data-src')) || coverHost(img.getAttribute('data-thumb'));
        const wrapper = img.closest(covers);
        if (!wrapper && !host && !deferredHost) continue;
        const rect = visibleRect(img);
        const wrapperRect = wrapper && visibleRect(wrapper);
        if (!rect && !wrapperRect) continue;

        const key = coverKey(img);
        // Retry public still images only, through the original image host.
        if (retry && rect && host && img.naturalWidth === 0 && !img.closest('picture') && !retryTargets.has(key)) {
            const url = new URL(source, document.baseURI);
            const match = /^\/(?:vi|vi_webp|an_webp)\/([A-Za-z0-9_-]{11})\//.exec(url.pathname);
            if (match && !url.username && !url.password && !url.port) {
                retryTargets.set(key, { img, source, fallback: url.origin + '/vi/' + match[1] + '/hqdefault.jpg' });
            }
        }
        if (!source || source.startsWith('data:')) {
            if (deferredHost || img.getAttribute('srcset')) record(key, wrapperRect || rect, 'deferred', deferredHost);
        } else if (!img.complete) {
            record(key, wrapperRect || rect, 'pending', host);
        } else if (img.naturalWidth === 0) {
            record(key, wrapperRect || rect, 'failed', host);
        } else if (rect) {
            record(key, rect, 'loaded', host);
        }
    }
    // Fall back to thumbnail-sized links in markup without a recognized card or slot.
    for (const link of document.querySelectorAll(videoLinks)) {
        if (link.closest(cards) || link.textContent.trim()) continue;
        const rect = visibleRect(link);
        if (rect && rect.width >= 64 && rect.height >= 40) record(coverKey(link), rect, 'empty');
    }

    if (retry) {
        const pageUrl = location.href;
        const now = Date.now();
        const jobs = Array.from(retryTargets.entries())
            .filter(([key]) => rows.get(key).status !== 'loaded')
            .slice(0, 8);
        const batch = { requested: jobs.length, loaded: 0, finished: false };
        window.__mtubeCoverRetry = batch;

        const attempts = jobs.map(([, { img, source, fallback }]) => new Promise(resolve => {
            const src = img.getAttribute('src');
            const srcset = img.getAttribute('srcset');
            const replacement = fallback + '?mt_retry=' + now;
            const probe = new Image();
            let applied = false;
            const timeout = setTimeout(finish, 10000);

            function loaded() {
                if (img.currentSrc === replacement && img.naturalWidth > 0) {
                    if (location.href === pageUrl && img.isConnected) batch.loaded++;
                    finish();
                }
            }

            function finish() {
                clearTimeout(timeout);
                probe.onload = probe.onerror = null;
                if (applied) {
                    img.removeEventListener('load', loaded);
                    img.removeEventListener('error', finish);
                }
                resolve();
            }

            probe.referrerPolicy = 'no-referrer';
            probe.onerror = finish;
            probe.onload = () => {
                if (location.href !== pageUrl || !img.isConnected || !visibleRect(img) ||
                    img.getAttribute('src') !== src || img.getAttribute('srcset') !== srcset ||
                    (img.currentSrc || src) !== source || img.naturalWidth > 0) {
                    finish();
                    return;
                }
                applied = true;
                img.addEventListener('load', loaded);
                img.addEventListener('error', finish);
                img.removeAttribute('srcset');
                img.src = replacement;
            };
            probe.src = replacement;
        }));

        Promise.all(attempts).then(() => { batch.finished = true; });
        return batch;
    }

    return {
        readyState: document.readyState,
        covers: Array.from(rows.values())
            .sort((a, b) => a.top - b.top || a.left - b.left)
            .map(row => [row.status, row.host])
    };
})
