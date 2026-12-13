package com.relay.run;

/** Status of one step (one node execution) in a run trace. */
public enum StepStatus {
    /** Attempt in flight (or the worker died mid-attempt - resume re-executes with the same idempotency key). */
    RUNNING,
    /** Transient failure; another attempt is scheduled after backoff. */
    RETRYING,
    /** Delay timer or approval pending. */
    WAITING,
    SUCCEEDED,
    FAILED,
    /** Run ended (cancel / reject) while this step was waiting. */
    CANCELLED;

    public String api() { return name().toLowerCase(); }
}
