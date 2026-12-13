package com.relay.approval;

public enum ApprovalStatus {
    PENDING, APPROVED, REJECTED,
    /** The run was cancelled while waiting; the approval is no longer actionable. */
    CLOSED;

    public String api() { return name().toLowerCase(); }
}
