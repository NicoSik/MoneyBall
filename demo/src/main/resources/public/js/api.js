/**
 * The only place that talks to the server.
 *
 * Every response funnels through `request`, so error handling, JSON parsing and
 * request cancellation are defined once. The server always answers a failure
 * with `{ "error": "..." }`, and that message is written to be shown to a
 * person, so it is surfaced verbatim.
 */

export class ApiError extends Error {
    constructor(message, status) {
        super(message);
        this.name = 'ApiError';
        this.status = status;
    }
}

async function request(path, options = {}) {
    let response;
    // FormData must set its own Content-Type, because only the browser knows
    // the multipart boundary. Declaring JSON here would corrupt the upload.
    const isMultipart = options.body instanceof FormData;
    try {
        response = await fetch(path, {
            headers: {
                Accept: 'application/json',
                ...(options.body && !isMultipart ? { 'Content-Type': 'application/json' } : {}),
            },
            ...options,
        });
    } catch (cause) {
        // fetch only rejects on a network-level failure, never on 4xx/5xx.
        if (cause.name === 'AbortError') throw cause;
        throw new ApiError('Cannot reach the server. Is it still running?', 0);
    }

    if (response.status === 204) return null;

    const text = await response.text();
    let body = null;
    if (text) {
        try {
            body = JSON.parse(text);
        } catch {
            throw new ApiError('The server sent a malformed response.', response.status);
        }
    }

    if (!response.ok) {
        throw new ApiError(body?.error ?? `Request failed (${response.status}).`, response.status);
    }
    return body;
}

const query = (params) => {
    const search = new URLSearchParams();
    for (const [key, value] of Object.entries(params)) {
        if (value !== undefined && value !== null && value !== '') search.set(key, value);
    }
    const string = search.toString();
    return string ? `?${string}` : '';
};

const post = (path, body) => request(path, { method: 'POST', body: JSON.stringify(body ?? {}) });

export const api = {
    // --- Multi-broker aggregator (real holdings, NOK) ----------------------
    holdings: () => request('/api/holdings'),
    holdingsHistory: () => request('/api/holdings/history'),
    previewImport: (file) => {
        const form = new FormData();
        form.append('file', file);
        return request('/api/holdings/import/preview', { method: 'POST', body: form });
    },
    commitImport: (previewId, overrides, skip) =>
        post('/api/holdings/import/commit', { previewId, overrides, skip }),

    /** Funds are typed in, then confirmed and committed like any import. */
    previewFunds: (accountName, broker, funds) =>
        post('/api/holdings/funds/preview', { accountName, broker, funds }),
    lookupInstrument: (q, currency, fund) => request(`/api/holdings/lookup${
        query(fund ? { q, currency, fund: true } : { q, currency })}`),
    /** Gives a holding that is not priced live the symbol picked for it. */
    fixMatch: (accountId, instrumentId, symbol) =>
        post(`/api/holdings/accounts/${encodeURIComponent(accountId)}/instruments/${
            encodeURIComponent(instrumentId)}/match`, { symbol }),
    etoroStatus: () => request('/api/holdings/etoro/status'),
    etoroSync: () => post('/api/holdings/etoro/sync'),
    bankStatus: () => request('/api/holdings/banks'),
    availableBanks: () => request('/api/holdings/banks/available'),
    connectBank: (bank) => post('/api/holdings/banks/connect', { bank }),
    completeBank: (url) => post('/api/holdings/banks/complete', { url }),
    syncBanks: () => post('/api/holdings/banks/sync'),

    /** The housing calculator; the money defaults to the holdings. */
    housing: (inputs, signal) =>
        request('/api/housing/calculate', { method: 'POST', body: JSON.stringify(inputs), signal }),

};
