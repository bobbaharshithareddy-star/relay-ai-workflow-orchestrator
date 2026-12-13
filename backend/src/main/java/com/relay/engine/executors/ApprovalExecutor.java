package com.relay.engine.executors;

import com.relay.engine.*;
import org.springframework.stereotype.Component;

/** {@code approval}: parks the run until a human decides. The resolved message is shown to the approver. */
@Component
public class ApprovalExecutor implements NodeExecutor {

    @Override
    public String type() { return "approval"; }

    @Override
    public NodeOutcome execute(NodeContext ctx) {
        return new NodeOutcome.AwaitApproval(ctx.text("message"));
    }
}
