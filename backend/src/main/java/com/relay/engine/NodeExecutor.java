package com.relay.engine;

/** Strategy for one catalog node type. Executors are stateless; all state lives in the database. */
public interface NodeExecutor {

    /** The catalog {@code type} this executor handles. */
    String type();

    NodeOutcome execute(NodeContext ctx) throws StepException;
}
