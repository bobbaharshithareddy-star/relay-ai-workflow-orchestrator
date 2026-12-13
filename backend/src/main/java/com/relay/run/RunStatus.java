package com.relay.run;

import java.util.EnumSet;
import java.util.Set;

/**
 * Run state machine.
 *
 * <pre>
 *   queued ──claim──▶ running ──next node──▶ running ... ──no next──▶ succeeded
 *     │                 │  │                                  
 *     │                 │  └─approval node──▶ waiting_approval ──approve──▶ queued
 *     │                 │                          │ reject / cancel
 *     │                 ├─step fails / cap ──▶ failed
 *     └──cancel──────────┴─cancel (between steps)──▶ cancelled ◀──┘
 * </pre>
 */
public enum RunStatus {
    QUEUED, RUNNING, WAITING_APPROVAL, SUCCEEDED, FAILED, CANCELLED;

    private static final Set<RunStatus> TERMINAL = EnumSet.of(SUCCEEDED, FAILED, CANCELLED);

    public boolean isTerminal() { return TERMINAL.contains(this); }

    public String api() { return name().toLowerCase(); }

    public static RunStatus fromApi(String s) { return RunStatus.valueOf(s.trim().toUpperCase()); }

    /** Legal transitions; anything else is a programming error. */
    public boolean canTransitionTo(RunStatus next) {
        return switch (this) {
            case QUEUED -> next == RUNNING || next == CANCELLED || next == FAILED;
            case RUNNING -> next == RUNNING || next == WAITING_APPROVAL || next == SUCCEEDED || next == FAILED || next == CANCELLED;
            case WAITING_APPROVAL -> next == QUEUED || next == CANCELLED;
            case SUCCEEDED, FAILED, CANCELLED -> false;
        };
    }
}
