/**
 * The shell: theme and palette toggles, and routing between the two screens,
 * Holdings and Housing. Each screen lives in its own module and renders itself.
 */

import { renderHoldingsView, teardownHoldingsChart } from './holdings.js';
import { renderHousingView, teardownHousing } from './housing.js';
import { toast } from './toast.js';
import { qs, qsa } from './dom.js';
import { safeStore } from './state.js';

const main = qs('#main');

// ======================================================================= theme

function initTheme() {
    qs('#theme-toggle').addEventListener('click', () => {
        const next = document.documentElement.dataset.theme === 'dark' ? 'light' : 'dark';
        document.documentElement.dataset.theme = next;
        safeStore('ticker.theme', next);
    });

    qs('#palette-toggle').addEventListener('click', () => {
        const root = document.documentElement;
        if (root.dataset.palette === 'accessible') {
            delete root.dataset.palette;
            safeStore('ticker.palette', 'default');
            toast('Standard green/red palette.', 'info');
        } else {
            root.dataset.palette = 'accessible';
            safeStore('ticker.palette', 'accessible');
            toast('Colour-blind-safe palette: blue is up, orange is down.', 'info');
        }
    });
}

// ===================================================================== routing

const ROUTES = {
    holdings: renderHoldingsView,
    housing: renderHousingView,
};

function navigate(path, { replace = false } = {}) {
    if (replace) history.replaceState({}, '', path);
    else history.pushState({}, '', path);
    handleRoute();
}

function handleRoute() {
    const name = location.pathname.replace(/^\/+|\/+$/g, '');
    if (!ROUTES[name]) {
        navigate('/holdings', { replace: true });
        return;
    }
    qsa('[data-route]').forEach((link) => {
        if (link.dataset.route === name) link.setAttribute('aria-current', 'page');
        else link.removeAttribute('aria-current');
    });
    // Each view owns timers or a chart; stop them before the next one renders.
    teardownHoldingsChart();
    teardownHousing();
    ROUTES[name](main);
}

function initRouting() {
    window.addEventListener('popstate', handleRoute);
    document.addEventListener('click', (event) => {
        const link = event.target.closest('a[data-link]');
        if (!link) return;
        // Let modified clicks open a new tab as the user expects.
        if (event.metaKey || event.ctrlKey || event.shiftKey || event.button !== 0) return;
        event.preventDefault();
        navigate(link.getAttribute('href'));
    });
}

initTheme();
initRouting();
handleRoute();
