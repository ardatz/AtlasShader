package dev.emrion.shaders.mod.gui;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.Component;

/**
 * Translates the pages' own texts. The English wording is the key (digits written as #), so a language file only lists
 * what it translates and everything else, a shader pack's own names included, shows as it is.
 */
public final class AtlasText {
	private AtlasText() {}

	private static final Pattern NUMBER = Pattern.compile("\\d+");

	public static String t(String text) {
		if (text == null || text.isEmpty()) return text;
		Matcher m = NUMBER.matcher(text);
		List<String> numbers = new ArrayList<>();
		while (m.find()) numbers.add(m.group());
		String key = "emberlight.t." + NUMBER.matcher(text).replaceAll("#");
		Language language = Language.getInstance();
		if (language.has(key)) {
			String out = language.getOrDefault(key);
			for (String n : numbers) out = out.replaceFirst("#", n);
			return out;
		}
		// "On · RTX style", "Unavailable: needs ...": translate the parts
		for (String split : new String[] {" · ", ": "}) {
			int i = text.indexOf(split);
			if (i > 0) return t(text.substring(0, i)) + split + t(text.substring(i + split.length()));
		}
		return text;
	}

	/** The same component in the game's language, keeping its colour. */
	public static Component t(Component c) {
		String text = c.getString(), out = t(text);
		return out.equals(text) ? c : Component.literal(out).withStyle(c.getStyle());
	}
}
