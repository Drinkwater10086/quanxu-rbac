package com.quanxu.rbac.ui;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("选择代次守卫")
class SelectionGateTest {
    @Test
    @DisplayName("未开始时不允许保存")
    void notFreshBeforeFirstLoad() {
        var gate = new SelectionGate();
        assertFalse(gate.isFresh());
    }

    @Test
    @DisplayName("加载完成后才允许保存")
    void freshAfterCompletion() {
        var gate = new SelectionGate();
        long token = gate.begin();
        assertFalse(gate.isFresh(), "加载中不能保存");
        gate.complete(token);
        assertTrue(gate.isFresh());
    }

    @Test
    @DisplayName("切换选中行后立即失效，旧结果被丢弃")
    void switchingSelectionInvalidatesPreviousLoad() {
        var gate = new SelectionGate();
        long first = gate.begin();
        gate.complete(first);
        assertTrue(gate.isFresh());

        gate.invalidate();
        assertFalse(gate.isFresh(), "切换后立即不能保存");

        gate.complete(first);
        assertFalse(gate.isFresh(), "过期的加载结果不能重新激活保存");

        long second = gate.begin();
        assertTrue(gate.isCurrent(second));
        gate.complete(second);
        assertTrue(gate.isFresh());
    }

    @Test
    @DisplayName("乱序完成时只有最新代次生效")
    void outOfOrderCompletionIgnored() {
        var gate = new SelectionGate();
        long first = gate.begin();
        gate.invalidate();
        long second = gate.begin();

        gate.complete(first);
        assertFalse(gate.isFresh(), "先返回的旧结果必须丢弃");

        gate.complete(second);
        assertTrue(gate.isFresh());
    }
}
