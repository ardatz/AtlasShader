package dev.emrion.shaders.mod.gui;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import org.jspecify.annotations.Nullable;

/**
 * The "Night Atlas" look of the Atlas Menu mod: plum panels with round corners, a teal accent that turns orange under the
 * pointer. With Atlas Menu installed its own animated backdrop is drawn behind the pages, else a plain night gradient.
 */
final class AtlasStyle {
	private AtlasStyle() {}

	static final int TEAL = 0xFF49D0C0, ORANGE = 0xFFE39A55, PLUM = 0xFF4E3F72, PLUM_OFF = 0xFF2D2542;

	private static final @Nullable MethodHandle BACKDROP = backdrop();

	private static @Nullable MethodHandle backdrop() {
		try {
			var theme = Class.forName("atlasmenu.AtlasTheme", false, AtlasStyle.class.getClassLoader());
			return MethodHandles.publicLookup().findStatic(theme, "drawScreenBackdrop",
					MethodType.methodType(void.class, GuiGraphicsExtractor.class, int.class, int.class, boolean.class));
		} catch (ReflectiveOperationException e) {
			return null; // no Atlas Menu, or a different version of it
		}
	}

	/** Over the world it stays see-through, so a shader pack's look can be judged behind the page. */
	static void backdrop(GuiGraphicsExtractor g, int width, int height, boolean inWorld) {
		if (BACKDROP != null) {
			try {
				BACKDROP.invokeExact(g, width, height, inWorld);
				return;
			} catch (Throwable ignored) {
				// fall back to the gradient below
			}
		}
		g.fillGradient(0, 0, width, height, inWorld ? 0xA40A0919 : 0xFF0A0919, inWorld ? 0xBC15112A : 0xFF15112A);
	}

	private static int inset(int radius, int row) {
		double dy = radius - row - 0.5;
		return Math.max(0, radius - (int) Math.floor(Math.sqrt(Math.max(0, radius * radius - dy * dy)) + 0.15));
	}

	private static int mix(int a, int b, float t) {
		int out = 0;
		for (int s = 0; s < 32; s += 8) out |= Math.round((a >>> s & 255) + ((b >>> s & 255) - (a >>> s & 255)) * t) << s;
		return out;
	}

	/** A round-cornered rectangle shaded from {@code top} to {@code bottom}. */
	static void fill(GuiGraphicsExtractor g, int x, int y, int w, int h, int radius, int top, int bottom) {
		if (w <= 0 || h <= 0) return;
		int r = Math.min(radius, Math.min(w / 2, h / 2));
		if (r <= 1) {
			g.fillGradient(x, y, x + w, y + h, top, bottom);
			return;
		}
		float span = Math.max(1, h - 1);
		for (int i = 0; i < r; i++) {
			int in = inset(r, i), low = h - 1 - i;
			g.fill(x + in, y + i, x + w - in, y + i + 1, mix(top, bottom, i / span));
			if (low > i) g.fill(x + in, y + low, x + w - in, y + low + 1, mix(top, bottom, low / span));
		}
		if (h > 2 * r) g.fillGradient(x, y + r, x + w, y + h - r, mix(top, bottom, r / span), mix(top, bottom, (h - 1 - r) / span));
	}

	static void fill(GuiGraphicsExtractor g, int x, int y, int w, int h, int radius, int color) {
		fill(g, x, y, w, h, radius, color, color);
	}

	/** The 1 px outline of {@link #fill}. */
	static void stroke(GuiGraphicsExtractor g, int x, int y, int w, int h, int radius, int color) {
		int r = Math.min(radius, Math.min(w / 2, h / 2));
		if (r <= 1) {
			g.outline(x, y, w, h, color);
			return;
		}
		int previous = inset(r, 0);
		g.fill(x + previous, y, x + w - previous, y + 1, color);
		g.fill(x + previous, y + h - 1, x + w - previous, y + h, color);
		if (h > 2 * r) {
			g.fill(x, y + r, x + 1, y + h - r, color);
			g.fill(x + w - 1, y + r, x + w, y + h - r, color);
		}
		for (int i = 1; i < r; i++) {
			int in = inset(r, i), end = Math.max(in + 1, previous), low = y + h - 1 - i;
			g.fill(x + in, y + i, x + end, y + i + 1, color);
			g.fill(x + w - end, y + i, x + w - in, y + i + 1, color);
			if (low > y + i) {
				g.fill(x + in, low, x + end, low + 1, color);
				g.fill(x + w - end, low, x + w - in, low + 1, color);
			}
			previous = in;
		}
	}

	/** Atlas's button body: soft shadow, plum gradient, a top highlight; under the pointer a warm wash and an orange rim. */
	static void button(GuiGraphicsExtractor g, int x, int y, int w, int h, boolean active, boolean hot) {
		int r = Math.min(6, Math.max(3, h / 4));
		if (!active) {
			fill(g, x, y, w, h, r, 0xCC131122, 0xCC100E1C);
			stroke(g, x, y, w, h, r, PLUM_OFF);
			return;
		}
		fill(g, x - 1, y, w + 2, h + 2, r + 1, 0x4003020A);
		fill(g, x, y, w, h, r, hot ? 0xFA2E244D : 0xEB1E1A36, hot ? 0xFA20183A : 0xEB151229);
		g.fill(x + r, y + 1, x + w - r, y + 2, 0x387868A8);
		if (hot) fill(g, x + 1, y + 1, w - 2, h - 2, r - 1, 0x21E39A55);
		stroke(g, x, y, w, h, r, hot ? ORANGE : 0xD14E3F72);
	}

	/** A settings row or tile, as Atlas Menu draws them. */
	static void card(GuiGraphicsExtractor g, int x, int y, int w, int h, boolean active, boolean hot) {
		fill(g, x, y, w, h, 5, active ? 0xEB221E3D : 0xCC131122, active ? 0xEB1A1730 : 0xCC100E1C);
		if (hot) fill(g, x + 1, y + 1, w - 2, h - 2, 4, 0x21E39A55);
		stroke(g, x, y, w, h, 5, !active ? PLUM_OFF : hot ? ORANGE : 0x99453868);
	}

	/** The panel behind a page's content. */
	static void panel(GuiGraphicsExtractor g, int x, int y, int w, int h) {
		fill(g, x - 3, y - 1, w + 6, h + 6, 13, 0x3003020A);
		fill(g, x, y, w, h, 10, 0xC7131027, 0xD61A1533);
		stroke(g, x, y, w, h, 10, 0xB35B4A85);
		g.fill(x + 12, y + 1, x + w - 12, y + 2, 0x5249D0C0);
	}
}
