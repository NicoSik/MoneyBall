package stockapp.web;

/** The request may not reach the app at all. Answered with 403. */
public final class Forbidden extends RuntimeException {

    public Forbidden(String message) {
        super(message);
    }
}
