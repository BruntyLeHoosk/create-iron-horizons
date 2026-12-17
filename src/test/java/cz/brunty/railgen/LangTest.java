package cz.brunty.railgen;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.BiConsumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;

import com.electronwill.nightconfig.core.UnmodifiableConfig;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;

import cz.brunty.railgen.plan.Hub;
import net.neoforged.neoforge.common.ModConfigSpec;

/** The language files: every language has the keys and placeholders of English, and the code names only those keys. */
class LangTest {

	private static final Path PROJECT = Path.of(System.getProperty("railgen.projectDir"));
	private static final Path LANG = PROJECT.resolve("src/main/resources/assets/create_railgen/lang");
	private static final Path SOURCES = PROJECT.resolve("src/main/java");
	/** Minecraft's own reading of a translation: %s, %2$s or %%; anything else shows the raw text. */
	private static final Pattern PLACEHOLDER = Pattern.compile("%(?:(\\d+)\\$)?([A-Za-z%]|$)");
	/** A string literal that looks like a key; one ending in a dot is completed by the code ("railgen.kind." + kind). */
	private static final Pattern KEY_LITERAL = Pattern.compile("\"((?:railgen|key|create_railgen)\\.[A-Za-z0-9_.]+)\"");
	private static final Pattern PROPERTY = Pattern.compile("System\\.getProperty\\(\\s*\"([^\"]+)\"");
	/** Keys NeoForge's config screen looks up from the config's names, not named in the code. */
	private static final String CONFIG = "create_railgen.configuration.";
	/** The config files as the config screen names them: create_railgen-common.toml and create_railgen-client.toml. */
	private static final List<String> CONFIG_FILES = List.of("create.railgen.common.toml", "create.railgen.client.toml");

	@Test
	void everyLanguageHasTheKeysAndArgumentsOfEnglish() throws IOException {
		Map<String, String> en = read(LANG.resolve("en_us.json"));
		List<Path> others = languages().stream().filter(f -> !f.getFileName().toString().equals("en_us.json")).toList();
		assertFalse(others.isEmpty(), "no translation next to en_us.json");
		for (Path file : others) {
			Map<String, String> lang = read(file);
			assertEquals(new TreeSet<>(en.keySet()), new TreeSet<>(lang.keySet()), file.toString());
			for (String key : en.keySet())
				assertEquals(arguments("en_us " + key, en.get(key)), arguments(file + " " + key, lang.get(key)),
					file + ": " + key);
		}
	}

	@Test
	void everyTranslationIsFilledInWithPlaceholdersMinecraftReads() throws IOException {
		for (Path file : languages())
			for (Map.Entry<String, String> e : read(file).entrySet()) {
				assertFalse(e.getValue().isBlank(), file + ": " + e.getKey() + " is empty");
				arguments(file + " " + e.getKey(), e.getValue());
			}
	}

	@Test
	void theCodeAndEnglishNameTheSameKeys() throws IOException {
		Map<String, String> en = read(LANG.resolve("en_us.json"));
		Map<String, Path> named = namedKeys();
		// NeoForge builds the Mods screen description key from the mod ID.
		named.put("fml.menu.mods.info.description.create_railgen", PROJECT.resolve("src/main/templates/META-INF/neoforge.mods.toml"));
		Set<String> prefixes = new TreeSet<>();
		named.forEach((key, file) -> {
			if (key.endsWith("."))
				prefixes.add(key);
			else
				assertTrue(en.containsKey(key), key + " in " + file + " is not in en_us.json (a system property is read with "
					+ "System.getProperty(\"" + key + "\"))");
		});
		for (String prefix : prefixes)
			assertTrue(en.keySet().stream().anyMatch(k -> k.startsWith(prefix)), "no key starts with " + prefix);
		for (String key : en.keySet())
			assertTrue(named.containsKey(key) || key.startsWith(CONFIG) || prefixes.stream().anyMatch(key::startsWith),
				key + " is not used by the code");
	}

	/**
	 * NeoForge's config screen names a setting or a section {@code create_railgen.configuration.<name>} and shows
	 * {@code <name>.tooltip} over it; where that is missing it shows the comment of the file, which no translation
	 * reaches. Every setting has both, the English tooltip is the comment, and no other config key is left over.
	 */
	@Test
	void everySettingHasANameAndATooltipOnTheConfigScreen() throws IOException, ReflectiveOperationException {
		Map<String, String> en = read(LANG.resolve("en_us.json"));
		Set<String> keys = new TreeSet<>();
		keys.add(CONFIG + "title");
		for (String file : CONFIG_FILES) {
			keys.add(CONFIG + "section." + file);
			keys.add(CONFIG + "section." + file + ".title");
		}
		for (ModConfigSpec spec : List.of(RailgenConfig.SPEC, clientSpec()))
			settings(spec, spec.getSpec(), List.of(), (key, comment) -> {
				keys.add(key);
				keys.add(key + ".tooltip");
				assertEquals(withoutDefaultAndRange(comment), en.get(key + ".tooltip"), key + ".tooltip");
			});
		assertEquals(keys, en.keySet().stream().filter(k -> k.startsWith(CONFIG))
			.collect(Collectors.toCollection(TreeSet::new)));
	}

	@Test
	void everyKindOfStationHasAName() throws IOException {
		Map<String, String> en = read(LANG.resolve("en_us.json"));
		for (Hub.Kind kind : Hub.Kind.values())
			assertTrue(en.containsKey("railgen.kind." + kind.name().toLowerCase(Locale.ROOT)), kind.toString());
	}

	/** The map's settings, kept by the client package to itself. */
	private static ModConfigSpec clientSpec() throws ReflectiveOperationException {
		Field spec = Class.forName("cz.brunty.railgen.client.MapConfig").getDeclaredField("SPEC");
		spec.setAccessible(true);
		return (ModConfigSpec) spec.get(null);
	}

	/** Every setting and section of {@code level} and below, with its key on the config screen and its comment. */
	private static void settings(ModConfigSpec spec, UnmodifiableConfig level, List<String> path,
		BiConsumer<String, String> each) {
		for (UnmodifiableConfig.Entry e : level.entrySet()) {
			List<String> at = new ArrayList<>(path);
			at.add(e.getKey());
			Object entry = e.getRawValue();
			if (entry instanceof ModConfigSpec.ValueSpec value) {
				each.accept(screenKey(value.getTranslationKey(), e.getKey()), value.getComment());
			} else {
				each.accept(screenKey(spec.getLevelTranslationKey(at), e.getKey()), spec.getLevelComment(at));
				settings(spec, (UnmodifiableConfig) entry, at, each);
			}
		}
	}

	private static String screenKey(String translationKey, String name) {
		return translationKey != null ? translationKey : CONFIG + name;
	}

	/** A comment as written in the code: NeoForge adds the default and the range of a number to it. */
	private static String withoutDefaultAndRange(String comment) {
		return comment.lines().filter(l -> !l.startsWith(" Default: ") && !l.startsWith(" Range: "))
			.collect(Collectors.joining(" "));
	}

	private static List<Path> languages() throws IOException {
		try (Stream<Path> files = Files.list(LANG)) {
			return files.filter(f -> f.toString().endsWith(".json")).sorted().toList();
		}
	}

	/** A language file read strictly: one object of distinct keys, each with a string. */
	private static Map<String, String> read(Path file) throws IOException {
		Map<String, String> entries = new LinkedHashMap<>();
		try (JsonReader json = new JsonReader(Files.newBufferedReader(file))) {
			json.beginObject();
			while (json.hasNext()) {
				String key = json.nextName();
				assertEquals(JsonToken.STRING, json.peek(), file + ": " + key);
				assertNull(entries.put(key, json.nextString()), file + ": " + key + " twice");
			}
			json.endObject();
			assertEquals(JsonToken.END_DOCUMENT, json.peek(), file + ": more after the object");
		}
		return entries;
	}

	/** The arguments a translation shows, counted from 0 as Minecraft does; fails on a placeholder Minecraft refuses. */
	private static Set<Integer> arguments(String where, String text) {
		Set<Integer> used = new TreeSet<>();
		Matcher m = PLACEHOLDER.matcher(text);
		int next = 0;
		int end = 0;
		while (m.find()) {
			assertFalse(text.substring(end, m.start()).contains("%"), where + ": stray % in \"" + text + "\"");
			end = m.end();
			if (m.group(0).equals("%%"))
				continue;
			assertEquals("s", m.group(2), where + ": " + m.group(0) + " in \"" + text + "\"");
			used.add(m.group(1) != null ? Integer.parseInt(m.group(1)) - 1 : next++);
		}
		assertFalse(text.substring(end).contains("%"), where + ": stray % in \"" + text + "\"");
		return used;
	}

	/** The key-like literals of the sources, with a file naming each; system properties left out. */
	private static Map<String, Path> namedKeys() throws IOException {
		assertTrue(Files.isDirectory(SOURCES), SOURCES.toAbsolutePath() + " not found: run the tests from the project");
		List<Path> files = new ArrayList<>();
		try (Stream<Path> walk = Files.walk(SOURCES)) {
			walk.filter(f -> f.toString().endsWith(".java")).forEach(files::add);
		}
		Map<String, Path> keys = new TreeMap<>();
		Set<String> properties = new TreeSet<>();
		for (Path file : files) {
			String source = Files.readString(file);
			KEY_LITERAL.matcher(source).results().forEach(r -> keys.putIfAbsent(r.group(1), file));
			PROPERTY.matcher(source).results().forEach(r -> properties.add(r.group(1)));
		}
		keys.keySet().removeAll(properties);
		assertFalse(keys.isEmpty(), "no keys found in " + SOURCES);
		return keys;
	}
}
