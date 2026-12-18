/**
 * Small shared helpers for the shell and the views.
 */

/** Stores a preference; private browsing can throw, and then it just does not persist. */
export function safeStore(key, value) {
    try {
        localStorage.setItem(key, value);
    } catch {
        /* Private browsing; the preference simply will not persist. */
    }
}
