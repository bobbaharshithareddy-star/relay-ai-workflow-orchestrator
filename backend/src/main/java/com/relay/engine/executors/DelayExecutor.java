package com.relay.engine.executors;

import com.relay.engine.*;
import org.springframework.stereotype.Component;

/**
 * {@code delay}: never sleeps on a worker thread. It asks the engine to persist a resume_at timestamp and
 * release the run; the queue makes it claimable again when the timer is due - surviving worker restarts.
 */
@Component
public class DelayExecutor implements NodeExecutor {

    @Override
    public String type() { return "delay"; }

    @Override
    public NodeOutcome execute(NodeContext ctx) throws StepException {
        double seconds = ctx.params().path("seconds").asDouble(-1);
        if (seconds < 0) throw StepException.permanent("invalid_param_value", "delay.seconds must be >= 0");
        return new NodeOutcome.Delay((long) Math.ceil(seconds));
    }
}
