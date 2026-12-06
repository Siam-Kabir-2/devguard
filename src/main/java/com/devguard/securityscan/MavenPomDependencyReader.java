package com.devguard.securityscan;

import com.devguard.securityscan.MavenDependencies.Declaration;
import com.devguard.securityscan.MavenDependencies.UnresolvedReason;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.xml.XMLConstants;
import javax.xml.parsers.ParserConfigurationException;
import javax.xml.parsers.SAXParserFactory;
import org.xml.sax.Attributes;
import org.xml.sax.InputSource;
import org.xml.sax.Locator;
import org.xml.sax.SAXException;
import org.xml.sax.SAXParseException;
import org.xml.sax.XMLReader;
import org.xml.sax.helpers.DefaultHandler;

/** Reads root declarations and a bounded subset of Maven version metadata. */
public final class MavenPomDependencyReader {

	private static final String POM_NAMESPACE = "http://maven.apache.org/POM/4.0.0";
	private static final List<String> ROOT_DEPENDENCY = List.of("project", "dependencies", "dependency");
	private static final List<String> MANAGED_DEPENDENCY =
			List.of("project", "dependencyManagement", "dependencies", "dependency");
	private static final List<String> PROPERTIES = List.of("project", "properties");
	private static final List<String> PARENT = List.of("project", "parent");
	private static final List<String> PROFILE = List.of("project", "profiles", "profile");
	private static final Set<String> PROFILE_DEPENDENCY_SECTIONS = Set.of("dependencies", "dependencyManagement", "properties");
	private static final Set<String> IDENTITY = Set.of("groupId", "artifactId", "version");
	private static final String BOOT_GROUP = "org.springframework.boot";
	private static final Pattern PROPERTY = Pattern.compile("\\$\\{([A-Za-z0-9_.-]+)}");
	private static final Set<String> FIELDS = Set.of("groupId", "artifactId", "version", "scope", "type",
			"classifier", "systemPath");
	private static final Set<String> SCOPES = Set.of("compile", "provided", "runtime", "test");
	static final int MAX_BYTES = 512 * 1024;
	static final int MAX_DEPTH = 32;
	static final int MAX_DECLARATIONS = 500;
	private static final int MAX_MANAGED_DECLARATIONS = 2000;
	private static final int MAX_FIELD_LENGTH = 256;
	private static final int MAX_INTERPOLATION_DEPTH = 8;
	private final Function<String, byte[]> bootBomSource;

	public MavenPomDependencyReader() {
		this(SpringBootBomSource::read);
	}

	MavenPomDependencyReader(Function<String, byte[]> bootBomSource) {
		this.bootBomSource = bootBomSource;
	}

	public MavenDependencies read(Path snapshotRoot) throws PomException {
		Handler pom = parse(readPom(snapshotRoot));
		Map<String, Fields> managed = managedVersions(pom.managed);
		Handler boot = needsBootMetadata(pom, managed) ? readBootBom(pom.parent) : null;
		Map<String, String> properties = new HashMap<>();
		if (boot != null) {
			properties.putAll(boot.properties);
			if (pom.managed.stream().noneMatch(Fields::mayOverrideInherited)) {
				Map<String, Fields> inherited = managedVersions(boot.managed);
				inherited.forEach(managed::putIfAbsent);
			}
		}
		properties.putAll(pom.properties);
		List<Declaration> declarations = pom.direct.stream()
			.map(fields -> fields.declaration(managed.get(fields.jarKey()), properties)).toList();
		return new MavenDependencies(declarations, pom.childModules, pom.profileDependencies);
	}

	private static boolean needsBootMetadata(Handler pom, Map<String, Fields> managed) {
		return pom.direct.stream().anyMatch(fields -> {
			String version = fields.values.get("version");
			if (version == null) {
				String key = fields.jarKey();
				if (key == null || !managed.containsKey(key)) {
					return key != null;
				}
				version = managed.get(key).values.get("version");
			}
			return version != null && version.contains("${") && interpolate(version, pom.properties, 0) == null;
		});
	}

	private Handler readBootBom(Map<String, String> parent) {
		String version = parent.get("version");
		if (!BOOT_GROUP.equals(parent.get("groupId")) || !"spring-boot-starter-parent".equals(parent.get("artifactId"))
				|| !parent.getOrDefault("relativePath", "").isEmpty() || !MavenCoordinate.exactVersion(version)) {
			return null;
		}
		byte[] bytes = bootBomSource.apply(version);
		if (bytes == null || bytes.length > MAX_BYTES) {
			return null;
		}
		try {
			Handler bom = parse(bytes);
			return BOOT_GROUP.equals(bom.identity.get("groupId"))
					&& "spring-boot-dependencies".equals(bom.identity.get("artifactId"))
					&& version.equals(bom.identity.get("version")) ? bom : null;
		}
		catch (PomException ex) {
			return null;
		}
	}

	private static Map<String, Fields> managedVersions(List<Fields> declarations) {
		Map<String, Fields> managed = new HashMap<>();
		for (Fields fields : declarations) {
			String key = fields.jarKey();
			if (key != null && managed.putIfAbsent(key, fields) != null) {
				managed.put(key, new Fields(fields.line));
			}
		}
		return managed;
	}

	private static String interpolate(String version, Map<String, String> properties, int depth) {
		if (version == null || !version.contains("${")) {
			return version;
		}
		if (depth == MAX_INTERPOLATION_DEPTH) {
			return null;
		}
		var matcher = PROPERTY.matcher(version);
		var resolved = new StringBuilder();
		while (matcher.find()) {
			String name = matcher.group(1);
			String value = name.startsWith("env.") || name.startsWith("settings.") || name.startsWith("project.")
					|| name.startsWith("pom.") ? null : interpolate(properties.get(name), properties, depth + 1);
			if (value == null || value.isBlank()) {
				return null;
			}
			matcher.appendReplacement(resolved, Matcher.quoteReplacement(value));
			if (resolved.length() > MAX_FIELD_LENGTH) {
				return null;
			}
		}
		matcher.appendTail(resolved);
		return resolved.length() <= MAX_FIELD_LENGTH && resolved.indexOf("${") < 0 ? resolved.toString() : null;
	}

	private static Handler parse(byte[] bytes) throws PomException {
		Handler handler = new Handler();
		try {
			XMLReader reader = secureReader();
			reader.setContentHandler(handler);
			reader.setErrorHandler(handler);
			reader.setEntityResolver((publicId, systemId) -> {
				throw new SAXException("External XML resolution denied.");
			});
			reader.parse(new InputSource(new ByteArrayInputStream(bytes)));
			return handler;
		}
		catch (LimitExceeded ex) {
			throw new PomException(Problem.POM_LIMIT);
		}
		catch (SAXException | IOException ex) {
			throw new PomException(Problem.POM_INVALID);
		}
	}

	private static byte[] readPom(Path snapshotRoot) throws PomException {
		try {
			Path root = snapshotRoot.toAbsolutePath().normalize();
			if (!root.equals(root.toRealPath()) || !Files.isDirectory(root, LinkOption.NOFOLLOW_LINKS)) {
				throw new PomException(Problem.POM_UNSAFE_PATH);
			}
			Path pom = root.resolve("pom.xml");
			BasicFileAttributes attributes;
			try {
				attributes = Files.readAttributes(pom, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
			}
			catch (NoSuchFileException ex) {
				throw new PomException(Problem.POM_MISSING);
			}
			if (!attributes.isRegularFile() || !pom.equals(pom.toRealPath())) {
				throw new PomException(Problem.POM_UNSAFE_PATH);
			}
			if (attributes.size() > MAX_BYTES) {
				throw new PomException(Problem.POM_LIMIT);
			}
			try (InputStream input = Files.newInputStream(pom, LinkOption.NOFOLLOW_LINKS)) {
				byte[] bytes = input.readNBytes(MAX_BYTES + 1);
				if (bytes.length > MAX_BYTES) {
					throw new PomException(Problem.POM_LIMIT);
				}
				return bytes;
			}
		}
		catch (IOException | SecurityException ex) {
			throw new PomException(Problem.POM_UNREADABLE);
		}
	}

	private static XMLReader secureReader() throws PomException {
		try {
			SAXParserFactory factory = SAXParserFactory.newDefaultInstance();
			factory.setNamespaceAware(true);
			factory.setXIncludeAware(false);
			factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
			factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
			factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
			factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
			XMLReader reader = factory.newSAXParser().getXMLReader();
			reader.setProperty(XMLConstants.ACCESS_EXTERNAL_DTD, "");
			reader.setProperty(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
			reader.setProperty("jdk.xml.elementAttributeLimit", "32");
			return reader;
		}
		catch (ParserConfigurationException | SAXException ex) {
			throw new PomException(Problem.POM_PARSER_CONFIGURATION);
		}
	}

	public enum Problem {
		POM_MISSING, POM_UNSAFE_PATH, POM_UNREADABLE, POM_LIMIT, POM_INVALID, POM_PARSER_CONFIGURATION
	}

	public static final class PomException extends Exception {

		private final Problem problem;

		private PomException(Problem problem) {
			super(problem.name());
			this.problem = problem;
		}

		public Problem problem() {
			return problem;
		}
	}

	private static final class LimitExceeded extends SAXException {
	}

	private static final class Handler extends DefaultHandler {

		private final List<String> path = new ArrayList<>();
		private final List<Fields> direct = new ArrayList<>();
		private final List<Fields> managed = new ArrayList<>();
		private final Map<String, String> properties = new HashMap<>();
		private final Map<String, String> parent = new HashMap<>();
		private final Map<String, String> identity = new HashMap<>();
		private Locator locator;
		private String namespace;
		private Fields fields;
		private Map<String, String> target;
		private String field;
		private StringBuilder value;
		private int fieldDepth;
		private boolean nestedField;
		private boolean oversizedProperty;
		private boolean childModules;
		private boolean profileDependencies;

		@Override
		public void setDocumentLocator(Locator locator) {
			this.locator = locator;
		}

		@Override
		public void startElement(String uri, String localName, String name, Attributes attributes) throws SAXException {
			if (path.isEmpty()) {
				if (!"project".equals(localName) || !(uri.isEmpty() || POM_NAMESPACE.equals(uri))) {
					throw new SAXException("Not a Maven project document.");
				}
				namespace = uri;
			}
			if (path.size() >= MAX_DEPTH) {
				throw new LimitExceeded();
			}
			if ("http://www.w3.org/2001/XInclude".equals(uri)) {
				throw new SAXException("External XML includes are disabled.");
			}
			path.add(namespace.equals(uri) ? localName : "");
			if (field != null) {
				nestedField = true;
			}
			else if (path.equals(ROOT_DEPENDENCY) || path.equals(MANAGED_DEPENDENCY)) {
				boolean isDirect = path.equals(ROOT_DEPENDENCY);
				List<Fields> declarations = isDirect ? direct : managed;
				if (declarations.size() >= (isDirect ? MAX_DECLARATIONS : MAX_MANAGED_DECLARATIONS)) {
					throw new LimitExceeded();
				}
				fields = new Fields(locator.getLineNumber());
				declarations.add(fields);
			}
			else if (path.equals(List.of("project", "modules", "module"))
					|| path.equals(List.of("project", "profiles", "profile", "modules", "module"))) {
				childModules = true;
			}
			else if (path.size() == 4 && path.subList(0, 3).equals(PROFILE)
					&& PROFILE_DEPENDENCY_SECTIONS.contains(path.getLast())) {
				profileDependencies = true;
			}
			else if (!path.getLast().isEmpty()) {
				int depth = path.size();
				if (fields != null && (depth == 4 && path.subList(0, 3).equals(ROOT_DEPENDENCY)
						|| depth == 5 && path.subList(0, 4).equals(MANAGED_DEPENDENCY)) && FIELDS.contains(localName)) {
					capture(fields.values, localName);
				}
				else if (depth == 3 && path.subList(0, 2).equals(PROPERTIES)) {
					capture(properties, localName);
				}
				else if (depth == 3 && path.subList(0, 2).equals(PARENT)
						&& (IDENTITY.contains(localName) || "relativePath".equals(localName))) {
					capture(parent, localName);
				}
				else if (depth == 2 && IDENTITY.contains(localName)) {
					capture(identity, localName);
				}
			}
		}

		private void capture(Map<String, String> values, String name) {
			target = values;
			field = name;
			fieldDepth = path.size();
			value = new StringBuilder();
			nestedField = false;
			oversizedProperty = false;
		}

		@Override
		public void characters(char[] chars, int start, int length) throws SAXException {
			if (value != null && path.size() == fieldDepth && !oversizedProperty) {
				if (length > MAX_FIELD_LENGTH - value.length()) {
					if (target != properties) {
						throw new LimitExceeded();
					}
					oversizedProperty = true;
					return;
				}
				value.append(chars, start, length);
			}
		}

		@Override
		public void endElement(String uri, String localName, String name) {
			if (field != null && path.size() == fieldDepth) {
				boolean duplicate = target.putIfAbsent(field, value.toString().strip()) != null;
				if (fields != null) {
					fields.invalid |= nestedField || duplicate;
				}
				else if (nestedField || duplicate || oversizedProperty) {
					target.put(field, "${}");
				}
				field = null;
				value = null;
				target = null;
			}
			else if (path.equals(ROOT_DEPENDENCY) || path.equals(MANAGED_DEPENDENCY)) {
				fields = null;
			}
			path.removeLast();
		}

		@Override
		public void error(SAXParseException exception) throws SAXException {
			throw exception;
		}

		@Override
		public void fatalError(SAXParseException exception) throws SAXException {
			throw exception;
		}
	}

	private static final class Fields {

		private final int line;
		private final Map<String, String> values = new HashMap<>();
		private boolean invalid;

		private Fields(int line) {
			this.line = line;
		}

		private String jarKey() {
			String group = values.get("groupId");
			String artifact = values.get("artifactId");
			return MavenCoordinate.validComponent(group) && MavenCoordinate.validComponent(artifact)
					&& "jar".equals(values.getOrDefault("type", "jar")) && !values.containsKey("classifier")
					? group + ":" + artifact : null;
		}

		private boolean mayOverrideInherited() {
			return "import".equals(values.get("scope"))
					|| List.of("groupId", "artifactId", "type", "classifier", "scope").stream()
						.anyMatch(key -> values.getOrDefault(key, "").contains("${"));
		}

		private Declaration declaration(Fields managed, Map<String, String> properties) {
			String group = values.get("groupId");
			String artifact = values.get("artifactId");
			String declaredVersion = values.get("version");
			String version = declaredVersion;
			String inheritedScope = "compile";
			if (managed != null && !managed.invalid && !managed.values.containsKey("systemPath")) {
				if (version == null) {
					version = managed.values.get("version");
				}
				inheritedScope = managed.values.getOrDefault("scope", inheritedScope);
			}
			String resolved = interpolate(version, properties, 0);
			String scope = values.getOrDefault("scope", inheritedScope);
			String type = values.getOrDefault("type", "jar");
			String classifier = values.get("classifier");
			UnresolvedReason reason = reason(group, artifact, resolved == null ? version : resolved, scope, type, classifier);
			MavenCoordinate coordinate = reason == null ? new MavenCoordinate(group, artifact, resolved) : null;
			return new Declaration(line, group, artifact, declaredVersion, scope, type, classifier, coordinate, reason);
		}

		private UnresolvedReason reason(String group, String artifact, String version, String scope, String type,
				String classifier) {
			if (invalid) {
				return UnresolvedReason.INVALID_DECLARATION;
			}
			if (!MavenCoordinate.validComponent(group) || !MavenCoordinate.validComponent(artifact)) {
				return UnresolvedReason.INVALID_COORDINATE;
			}
			if (version == null || version.isEmpty()) {
				return UnresolvedReason.MISSING_VERSION;
			}
			if (version.contains("${")) {
				return UnresolvedReason.PROPERTY_VERSION;
			}
			if (!MavenCoordinate.exactVersion(version)) {
				return UnresolvedReason.NON_EXACT_VERSION;
			}
			if (!SCOPES.contains(scope) || !"jar".equals(type) || classifier != null || values.containsKey("systemPath")) {
				return UnresolvedReason.UNSUPPORTED_ARTIFACT;
			}
			return null;
		}
	}
}
