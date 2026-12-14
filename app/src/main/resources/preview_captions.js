// Shows an image's alt text as a caption when the image is displayed wider than
// 128px. Images rendered as <figure> (alone in their paragraph) already have a
// <figcaption>; it is hidden for small images. Other images get a caption span
// inserted after them. Emoji and keyboard-symbol images are skipped.
(function () {
    var MIN_WIDTH = 128;

    function apply(img) {
        var alt = (img.getAttribute('alt') || '').trim();
        if (!alt) return;
        var big = img.offsetWidth > MIN_WIDTH;
        var figure = img.closest('figure');
        if (figure) {
            var cap = figure.querySelector('figcaption');
            if (cap) cap.style.display = big ? '' : 'none';
            return;
        }
        var anchor = (img.parentElement && img.parentElement.tagName === 'A'
                && img.parentElement.children.length === 1) ? img.parentElement : img;
        var next = anchor.nextSibling;
        var existing = (next && next.nodeType === 1 && next.classList.contains('pp-caption')) ? next : null;
        if (big && !existing) {
            var span = document.createElement('span');
            span.className = 'pp-caption';
            span.textContent = alt;
            anchor.parentNode.insertBefore(span, anchor.nextSibling);
        } else if (!big && existing) {
            existing.parentNode.removeChild(existing);
        }
    }

    window.ppCaptions = function () {
        document.querySelectorAll('img[alt]').forEach(function (img) {
            if (img.classList.contains('emoji') || img.classList.contains('kbd-symbol')) return;
            if (img.complete && img.naturalWidth > 0) {
                apply(img);
            } else {
                img.addEventListener('load', function () { apply(img); }, { once: true });
            }
        });
    };

    var resizeTimer = null;
    window.addEventListener('resize', function () {
        clearTimeout(resizeTimer);
        resizeTimer = setTimeout(window.ppCaptions, 150);
    });

    if (document.readyState === 'loading') {
        document.addEventListener('DOMContentLoaded', window.ppCaptions);
    } else {
        window.ppCaptions();
    }
})();
