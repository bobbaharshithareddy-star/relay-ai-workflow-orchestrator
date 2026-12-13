package com.relay.run;

import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/runs")
public class RunController {

    private final RunService runs;

    public RunController(RunService runs) {
        this.runs = runs;
    }

    @GetMapping
    public List<Map<String, Object>> list(@RequestParam(required = false) String workflowId,
                                          @RequestParam(required = false, name = "workflow_id") String workflowIdSnake,
                                          @RequestParam(required = false) String status,
                                          @RequestParam(defaultValue = "100") int limit) {
        String wf = workflowId != null ? workflowId : workflowIdSnake;
        return runs.list(wf, status, limit).stream().map(RunView::summary).toList();
    }

    /** Full run trace: resolved inputs, outputs, attempts, timing, token usage per step. */
    @GetMapping("/{runId}")
    public Map<String, Object> get(@PathVariable String runId) {
        RunEntity run = runs.get(runId);
        return RunView.detail(run, runs.steps(runId));
    }

    @PostMapping("/{runId}/cancel")
    public Map<String, Object> cancel(@PathVariable String runId) {
        RunEntity run = runs.cancel(runId, "operator");
        return RunView.detail(run, runs.steps(runId));
    }
}
