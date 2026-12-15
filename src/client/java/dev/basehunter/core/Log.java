package dev.basehunter.core;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class Log {
	private static final Logger L = LoggerFactory.getLogger("basehunter");
	private Log() { }
	public static void info(String s) { L.info(s); }
	public static void err(String where, Throwable t) { L.error("[{}] {}", where, t.toString(), t); }
}
