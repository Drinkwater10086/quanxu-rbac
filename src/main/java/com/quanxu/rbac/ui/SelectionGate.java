package com.quanxu.rbac.ui;

/**
 * 面板里「当前选中行」的异步加载守卫。
 *
 * <p>数据库查询在后台线程完成，用户可能在结果回来之前就切换到另一行。
 * 每次切换选中行调用 {@link #begin()} 取一个代次；只有代次仍然有效时
 * {@link #complete(long)} 才把该行标记为「已加载」，其余结果一律丢弃。
 * 保存按钮只在 {@link #isFresh()} 为真时可用，避免把上一行的数据写给当前行。
 */
public final class SelectionGate {
    private long generation;
    private long loadedGeneration = -1;

    /** 开始一次加载，返回本次代次。切换选中行时必须重新调用。 */
    public long begin() {
        return ++generation;
    }

    /** 结果是否仍属于当前选中行。 */
    public boolean isCurrent(long token) {
        return token == generation;
    }

    /** 标记当前代次已加载完成；过期代次调用不会产生任何效果。 */
    public void complete(long token) {
        if (token == generation) {
            loadedGeneration = token;
        }
    }

    /** 当前选中行的数据是否已经加载完成。 */
    public boolean isFresh() {
        return generation > 0 && loadedGeneration == generation;
    }

    /** 清空选中（例如刷新列表后没有行），使保存立即失效。 */
    public void invalidate() {
        generation++;
        loadedGeneration = -1;
    }
}
