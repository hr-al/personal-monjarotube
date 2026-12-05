(() => {
    if (location.protocol !== 'https:' ||
        !['m.youtube.com', 'www.youtube.com', 'youtube.com', 'music.youtube.com'].includes(location.hostname)) return null;

    const container = 'ytm-thumbnail-cover, ytd-thumbnail, .video-thumbnail-container-large, .video-thumbnail-container-compact, .ytThumbnailViewModelImage, .media-item-thumbnail-container';
    const rows = [];
    function coverHost(src) {
        if (!src) return '';
        try {
            const url = new URL(src, document.baseURI);
            if (url.protocol === 'https:' && /^(i[0-9]*\.ytimg\.com|img\.youtube\.com)$/.test(url.hostname) &&
                /^\/(vi|vi_webp|vi_live|an_webp)\//.test(url.pathname)) return url.hostname;
        } catch (_) {}
        return '';
    }
    for (const img of document.images) {
        const wrapper = img.closest(container);
        const current = coverHost(img.currentSrc || img.getAttribute('src'));
        const deferred = coverHost(img.getAttribute('data-src') || img.getAttribute('data-thumb'));
        if (!wrapper && !current && !deferred) continue;
        let rect = img.getBoundingClientRect();
        if ((!rect.width || !rect.height) && wrapper) rect = wrapper.getBoundingClientRect();
        if (!rect.width || !rect.height || rect.bottom <= 0 || rect.right <= 0 ||
            rect.top >= innerHeight || rect.left >= innerWidth) continue;
        const style = getComputedStyle(img);
        if (style.display === 'none' || style.visibility === 'hidden') continue;
        const source = img.currentSrc || img.getAttribute('src') || '';
        const placeholder = !source || source.startsWith('data:');
        const status = placeholder ? 'deferred' : !img.complete ? 'pending' :
            img.naturalWidth > 0 ? 'loaded' : 'failed';
        rows.push({ top: rect.top, left: rect.left, status, host: current || deferred });
    }
    rows.sort((a, b) => a.top - b.top || a.left - b.left);
    return rows.map(row => [row.status, row.host]);
})()
