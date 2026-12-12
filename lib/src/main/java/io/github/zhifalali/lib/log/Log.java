package io.github.zhifalali.lib.log;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 统一日志出口：所有输出带 {@code [zhifalali]} 前缀（任务书 §6 失败取证要求）。
 */
public final class Log {

    private static final Logger LOGGER = LoggerFactory.getLogger("zhifalali");

    private Log() {
    }

    public static void info(String message, Object... args) {
        LOGGER.info("[zhifalali] " + message, args);
    }

    public static void warn(String message, Object... args) {
        LOGGER.warn("[zhifalali] " + message, args);
    }

    public static void error(String message, Object... args) {
        LOGGER.error("[zhifalali] " + message, args);
    }

    /** 带阶段的日志，例如 {@code stage("M1")}。 */
    public static void stage(String milestone, String message, Object... args) {
        LOGGER.info("[zhifalali][" + milestone + "] " + message, args);
    }
}