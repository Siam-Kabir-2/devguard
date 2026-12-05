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

/** Reads declarations from a trusted provider's private snapshot without evaluating a Maven model. */
public final class MavenPomDependencyReader {

	private static final String POM_NAMESPACE = "http://maven.apache.org/POM/4.0.0";
	private static final List<String> ROOT_DEPENDENCY = List.of("project", "dependencies", "dependency");
	private static final Set<String> FIELDS = Set.of("groupId", "artifactId", "version", "scope", "type",
			"classifier", "systemPath");
	private static final Set<String> SCOPES = Set.of("compile", "provided", "runtime", "test");
	static final int MAX_BYTES = 512 * 1024;
	static final int MAX_DEPTH = 32;
	static final int MAX_DECLARATIONS = 500;
	private static final int MAX_FIELD_LENGTH = 256;

	public MavenDependencies read(Path snapshotRoot) throws PomException {
		byte[] bytes = readPom(snapshotRoot);
		Handler handler = new Handler();
		try {
			XMLReader reader = secureReader();
			reader.setContentHandler(handler);
			reader.setErrorHandler(handler);
			reader.setEntityResolver((publicId, systemId) -> {
				throw new SAXException("External XML resolution denied.");
			});
			reader.parse(new InputSource(new ByteArrayInputStream(bytes)));
			return new MavenDependencies(handler.declarations, handler.childModules, handler.profileDependencies);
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
		private final List<Declaration> declarations = new ArrayList<>();
		private Locator locator;
		private String namespace;
		private Fields fields;
		private String field;
		private StringBuilder value;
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
			if (path.equals(ROOT_DEPENDENCY)) {
				if (declarations.size() >= MAX_DECLARATIONS) {
					throw new LimitExceeded();
				}
				fields = new Fields(locator.getLineNumber());
			}
			else if (path.equals(List.of("project", "modules", "module"))
					|| path.equals(List.of("project", "profiles", "profile", "modules", "module"))) {
				childModules = true;
			}
			else if (path.equals(List.of("project", "profiles", "profile", "dependencies", "dependency"))) {
				profileDependencies = true;
			}
			else if (fields != null && path.size() == 4 && FIELDS.contains(path.getLast())) {
				field = localName;
				value = new StringBuilder();
			}
			else if (field != null) {
				fields.invalid = true;
			}
		}

		@Override
		public void characters(char[] chars, int start, int length) throws SAXException {
			if (value != null && path.size() == 4) {
				if (length > MAX_FIELD_LENGTH - value.length()) {
					throw new LimitExceeded();
				}
				value.append(chars, start, length);
			}
		}

		@Override
		public void endElement(String uri, String localName, String name) {
			if (field != null && path.size() == 4) {
				fields.invalid |= fields.values.putIfAbsent(field, value.toString().strip()) != null;
				field = null;
				value = null;
			}
			else if (fields != null && path.size() == 3) {
				declarations.add(fields.declaration());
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

		private Declaration declaration() {
			String group = values.get("groupId");
			String artifact = values.get("artifactId");
			String version = values.get("version");
			String scope = values.getOrDefault("scope", "compile");
			String type = values.getOrDefault("type", "jar");
			String classifier = values.get("classifier");
			UnresolvedReason reason = reason(group, artifact, version, scope, type, classifier);
			MavenCoordinate coordinate = reason == null ? new MavenCoordinate(group, artifact, version) : null;
			return new Declaration(line, group, artifact, version, scope, type, classifier, coordinate, reason);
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
