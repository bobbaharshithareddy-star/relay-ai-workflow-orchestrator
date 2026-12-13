package com.relay.workflow;

import java.util.ArrayList;
import java.util.List;

/** Outcome of publish validation: hard errors block publishing, warnings are informational. */
public class ValidationResult {

    public record Issue(String code, String message, String nodeId) {}

    private final List<Issue> errors = new ArrayList<>();
    private final List<Issue> warnings = new ArrayList<>();

    public void error(String code, String nodeId, String message) { errors.add(new Issue(code, message, nodeId)); }

    public void warn(String code, String nodeId, String message) { warnings.add(new Issue(code, message, nodeId)); }

    public boolean valid() { return errors.isEmpty(); }
    public List<Issue> errors() { return errors; }
    public List<Issue> warnings() { return warnings; }
}
