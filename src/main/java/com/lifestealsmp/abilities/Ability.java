package com.lifestealsmp.abilities;

/** One activatable ability. cooldownPath is the config key (seconds), or null if the ability manages its own cooldown. */
public record Ability(String id, String name, String weapon, Trigger def, String cooldownPath, String description, String icon) {}
