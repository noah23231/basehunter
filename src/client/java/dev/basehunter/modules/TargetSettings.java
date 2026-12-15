package dev.basehunter.modules;

import java.util.function.Consumer;

import dev.basehunter.core.Setting;
import dev.basehunter.util.Targets;

/** Shared target filter block for the combat modules. */
final class TargetSettings {
	final Setting.Bool players, hostile, passive, ignoreFriends, ignoreInvisible, los;
	final Setting.Choice priority;

	TargetSettings(Consumer<Setting<?>> add) {
		players = new Setting.Bool("Target players", "Attack other players.", true);
		hostile = new Setting.Bool("Target hostile mobs", "Attack monsters.", false);
		passive = new Setting.Bool("Target passive mobs", "Attack animals/villagers etc.", false);
		ignoreFriends = new Setting.Bool("Ignore friends", "Skip names listed in config/basehunter-friends.txt.", true);
		ignoreFriends.showIf(players::on);
		ignoreInvisible = new Setting.Bool("Ignore invisible", "Skip invisible entities.", false);
		los = new Setting.Bool("Require line of sight", "Skip targets you cannot see.", true);
		priority = new Setting.Choice("Priority", "How to choose between several valid targets.", "Closest", "Closest", "Lowest HP", "Highest HP");
		for (Setting<?> s : new Setting<?>[]{players, hostile, passive, ignoreFriends, ignoreInvisible, los, priority}) add.accept(s);
	}

	Targets.Filter filter() {
		return new Targets.Filter(players.on(), hostile.on(), passive.on(), ignoreFriends.on(), ignoreInvisible.on(), los.on(), priority.get());
	}
}
