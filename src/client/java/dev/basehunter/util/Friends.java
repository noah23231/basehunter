package dev.basehunter.util;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

import dev.basehunter.core.Config;
import dev.basehunter.core.Log;

/** config/basehunter-friends.txt : one player name per line. Matching is case-insensitive. */
public final class Friends {
	private static final Set<String> NAMES = new HashSet<>();
	private Friends() { }

	public static Path file() { return Config.dir().resolve("basehunter-friends.txt"); }

	public static void reload() {
		NAMES.clear();
		try {
			if (!Files.exists(file())) { Files.writeString(file(), "# one player name per line\n"); return; }
			for (String l : Files.readAllLines(file())) {
				l = l.trim();
				if (!l.isEmpty() && !l.startsWith("#")) NAMES.add(l.toLowerCase(Locale.ROOT));
			}
		} catch (IOException e) { Log.err("friends", e); }
	}

	public static boolean is(String name) { return NAMES.contains(name.toLowerCase(Locale.ROOT)); }
}
