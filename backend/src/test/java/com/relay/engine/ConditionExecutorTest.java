package com.relay.engine;

import com.relay.engine.executors.ConditionExecutor;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ConditionExecutorTest {

    @Test
    void comparesNumericallyAndTextually() throws Exception {
        assertThat(ConditionExecutor.evaluate("250", "greater_than", "100")).isTrue();
        assertThat(ConditionExecutor.evaluate("40", "greater_than", "100")).isFalse();
        assertThat(ConditionExecutor.evaluate("9", "less_than", "10.5")).isTrue();
        assertThat(ConditionExecutor.evaluate("refund_request", "equals", "refund_request")).isTrue();
        assertThat(ConditionExecutor.evaluate("complaint", "not_equals", "refund_request")).isTrue();
        assertThat(ConditionExecutor.evaluate("hello world", "contains", "world")).isTrue();
    }

    @Test
    void nonNumericComparisonFailsClearly() {
        assertThatThrownBy(() -> ConditionExecutor.evaluate("abc", "greater_than", "1"))
                .isInstanceOf(StepException.class).hasMessageContaining("numeric");
    }
}
