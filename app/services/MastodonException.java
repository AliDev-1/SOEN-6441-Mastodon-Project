package services;

/**
 * Describes a safe application error without exposing tokens or upstream bodies.
 *
 * <p>AI assistance: implementation support for Phase 4 error handling.</p>
 * @author Nabeel Ali
 */
public final class MastodonException extends RuntimeException {
    /** The HTTP status the application should return to its caller. */
    private final int status;
    /** Whether another fetch may recover. */
    private final boolean retryable;
    /** Minimum delay specified by the server. */
    private final java.time.Duration retryAfter;

    /**
     * Creates an error with a controlled, user-readable message.
     * @param status the application HTTP status
     * @param message the safe explanation
     * @author Nabeel Ali
     */
    public MastodonException(int status, String message) {
        this(status, message, true, java.time.Duration.ZERO);
    }

    /** Supplies recovery information to the live supervisor.
     * @param status application HTTP status
     * @param message safe explanation
     * @param retryable whether the supervisor should retry
     * @param retryAfter server-requested minimum delay
     * @author Nabeel Ali */
    public MastodonException(int status, String message, boolean retryable, java.time.Duration retryAfter) {
        super(message);
        this.retryable = retryable;
        this.retryAfter = retryAfter;
        this.status = status;
    }

    /** Returns the recovery policy.
     * @return whether to retry
     * @author Nabeel Ali */
    public boolean retryable() { return retryable; }

    /** Returns the minimum retry delay.
     * @return minimum delay
     * @author Nabeel Ali */
    public java.time.Duration retryAfter() { return retryAfter; }

    /**
     * Returns the status for the future controller error response.
     * @return the application HTTP status
     * @author Nabeel Ali
     */
    public int getStatus() {
        return status;
    }
}
