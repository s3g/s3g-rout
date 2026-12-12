'use strict';

// YouTube requires an HTTP referrer to play an embedded video.
if ((location.protocol === 'https:' || location.protocol === 'http:') && window.origin !== 'null') {
    const player = document.getElementById('performance-player');
    player.replaceWith(player.content);
}
