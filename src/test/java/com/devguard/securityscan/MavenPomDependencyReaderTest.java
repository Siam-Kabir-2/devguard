package com.devguard.securityscan;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.devguard.securityscan.MavenDependencies.Declaration;
import com.devguard.securityscan.MavenDependencies.UnresolvedReason;
import com.devguard.securityscan.MavenPomDependencyReader.PomException;
import com.devguard.securityscan.MavenPomDependencyReader.Problem;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class MavenPomDependencyReaderTest {

	private static final String REPORT_SHA = "394cd7e5b5230de37658e80b1966479c0e43777e";
	private static final String BOOT_PARENT = """
			<parent><groupId>org.springframework.boot</groupId><artifactId>spring-boot-starter-parent</artifactId>
			  <version>4.2.0</version><relativePath/></parent>
			""";

	@TempDir
	Path root;

	private final MavenPomDependencyReader reader = new MavenPomDependencyReader();

	@Test
	void checksAllDirectDependenciesFromThePreviouslyPartialDevGuardReport() throws Exception {
		Files.write(root.resolve("pom.xml"), fixture("devguard-394cd7e.xml"));
		byte[] bom = fixture("spring-boot-dependencies-4.2.0.xml");
		var requests = new AtomicInteger();
		var scanner = new DependencyScanner(new MavenPomDependencyReader(version -> {
			assertThat(version).isEqualTo("4.2.0");
			requests.incrementAndGet();
			return bom;
		}), coordinates -> {
			assertThat(coordinates).hasSize(20).contains(
					new MavenCoordinate("org.springframework.boot", "spring-boot-starter-webmvc", "4.2.0"),
					new MavenCoordinate("net.sourceforge.pmd", "pmd-java", "7.29.0"),
					new MavenCoordinate("org.postgresql", "postgresql", "42.7.14"),
					new MavenCoordinate("org.flywaydb", "flyway-database-postgresql", "12.11.0"),
					new MavenCoordinate("org.thymeleaf.extras", "thymeleaf-extras-springsecurity6", "3.1.7.RELEASE"));
			return new VulnerabilityProvider.Lookup(coordinates, List.of(), Set.of(), 0);
		});

		var result = scanner.scan(root, REPORT_SHA);

		assertThat(requests).hasValue(1);
		assertThat(result.outcome()).isEqualTo(DependencyScanResult.Outcome.SUCCESS);
		assertThat(result.coverage()).isEqualTo(new DependencyScanResult.Coverage(20, 0, 20, 20, false, false, 0));
		assertThat(result.reasonCodes()).isEmpty();
		assertThat(result.declarations()).filteredOn(declaration -> "pmd-java".equals(declaration.artifactId()))
			.extracting(Declaration::version).containsExactly("${pmd.version}");
	}

	@Test
	void appliesExplicitAndLocalManagedOverridesBeforeInheritedSpringBootVersions() throws Exception {
		write("<project>" + BOOT_PARENT + """
				<dependencies>
				  <dependency><groupId>org.postgresql</groupId><artifactId>postgresql</artifactId><version>${explicit}</version></dependency>
				  <dependency><groupId>org.flywaydb</groupId><artifactId>flyway-database-postgresql</artifactId></dependency>
				  <dependency><groupId>org.thymeleaf.extras</groupId><artifactId>thymeleaf-extras-springsecurity6</artifactId></dependency>
				</dependencies>
				<dependencyManagement><dependencies>
				  <dependency><groupId>org.postgresql</groupId><artifactId>postgresql</artifactId><version>42.0</version></dependency>
				  <dependency><groupId>org.flywaydb</groupId><artifactId>flyway-database-postgresql</artifactId><version>${local.flyway}</version></dependency>
				</dependencies></dependencyManagement>
				<properties><explicit>${pg.major}.7</explicit><pg.major>42</pg.major><local.flyway>13.0</local.flyway>
				  <thymeleaf-extras-springsecurity.version>3.1.8.RELEASE</thymeleaf-extras-springsecurity.version></properties>
				<profiles><profile><properties><local.flyway>13.1</local.flyway></properties></profile></profiles>
				</project>
				""");
		byte[] bom = fixture("spring-boot-dependencies-4.2.0.xml");

		var dependencies = new MavenPomDependencyReader(version -> bom).read(root);

		assertThat(dependencies.declarations()).extracting(Declaration::coordinate).containsExactly(
				new MavenCoordinate("org.postgresql", "postgresql", "42.7"),
				new MavenCoordinate("org.flywaydb", "flyway-database-postgresql", "13.0"),
				new MavenCoordinate("org.thymeleaf.extras", "thymeleaf-extras-springsecurity6", "3.1.8.RELEASE"));
		assertThat(dependencies.profileDependenciesDeclared()).isTrue();
	}

	@Test
	void keepsPartialEvidenceWhenBootMetadataIsUnavailableOrInvalid() throws Exception {
		Files.write(root.resolve("pom.xml"), fixture("devguard-394cd7e.xml"));
		var unavailable = new MavenPomDependencyReader(version -> null);
		var invalid = new MavenPomDependencyReader(version -> "<project><version>0</version></project>"
			.getBytes(StandardCharsets.UTF_8));
		for (var pomReader : List.of(unavailable, invalid)) {
			var scanner = new DependencyScanner(pomReader, coordinates ->
					new VulnerabilityProvider.Lookup(coordinates, List.of(), Set.of(), 0));
			var result = scanner.scan(root, REPORT_SHA);
			assertThat(result.outcome()).isEqualTo(DependencyScanResult.Outcome.PARTIAL);
			assertThat(result.coverage()).isEqualTo(new DependencyScanResult.Coverage(20, 17, 3, 3, false, false, 0));
			assertThat(result.reasonCodes()).containsExactly("UNRESOLVED_DECLARATIONS");
		}
	}

	@Test
	void ignoresCustomParentAndLeavesCyclicAndExternalPropertiesUnresolved() throws Exception {
		write("<project>" + BOOT_PARENT.replace("<relativePath/>", "<relativePath>parent/pom.xml</relativePath>") + """
				<properties><cycle>${other}</cycle><other>${cycle}</other><env.VERSION>5.0</env.VERSION></properties>
				<dependencies>
				  <dependency><groupId>org.postgresql</groupId><artifactId>postgresql</artifactId></dependency>
				  <dependency><groupId>org.example</groupId><artifactId>cyclic</artifactId><version>${cycle}</version></dependency>
				  <dependency><groupId>org.example</groupId><artifactId>external</artifactId><version>${env.VERSION}</version></dependency>
				</dependencies></project>
				""");
		var declarations = new MavenPomDependencyReader(version -> {
			throw new AssertionError("A custom parent must not trigger a fetch");
		}).read(root).declarations();

		assertThat(declarations).extracting(Declaration::unresolvedReason).containsExactly(
				UnresolvedReason.MISSING_VERSION, UnresolvedReason.PROPERTY_VERSION, UnresolvedReason.PROPERTY_VERSION);
	}

	@Test
	void leavesInheritedVersionsUnresolvedWhenRootImportsAnUnsupportedBom() throws Exception {
		write("<project>" + BOOT_PARENT + """
				<dependencyManagement><dependencies>
				  <dependency><groupId>org.example</groupId><artifactId>unresolved-bom</artifactId>
				    <version>1</version><type>pom</type><scope>import</scope></dependency>
				</dependencies></dependencyManagement>
				<dependencies>
				  <dependency><groupId>org.postgresql</groupId><artifactId>postgresql</artifactId></dependency>
				</dependencies></project>
				""");
		byte[] bom = fixture("spring-boot-dependencies-4.2.0.xml");
		assertThat(new MavenPomDependencyReader(version -> bom).read(root).declarations())
			.extracting(Declaration::unresolvedReason).containsExactly(UnresolvedReason.MISSING_VERSION);
	}

	@Test
	void readsOnlyDirectRootEntriesAndPreservesDeclarationLocationAndScope() throws Exception {
		write("""
				<m:project xmlns:m="http://maven.apache.org/POM/4.0.0" xmlns:x="urn:foreign">
				  <m:dependencyManagement><m:dependencies>
				    <m:dependency><m:groupId>org.example</m:groupId><m:artifactId>managed</m:artifactId>
				      <m:version>2.0</m:version></m:dependency>
				  </m:dependencies></m:dependencyManagement>
				  <m:dependencies>
				    <x:dependency><x:groupId>org.example</x:groupId></x:dependency>
				    <m:dependency>
				      <m:groupId> org.example </m:groupId><m:artifactId>core</m:artifactId>
				      <m:version>1.2.3-RC1</m:version><m:scope>runtime</m:scope>
				    </m:dependency>
				  </m:dependencies>
				  <m:modules><m:module>child</m:module></m:modules>
				  <m:profiles><m:profile><m:dependencies><m:dependency/></m:dependencies></m:profile></m:profiles>
				</m:project>
				""");
		MavenDependencies pom = reader.read(root);
		assertThat(pom.childModulesDeclared()).isTrue();
		assertThat(pom.profileDependenciesDeclared()).isTrue();
		assertThat(pom.declarations()).containsExactly(new Declaration(8, "org.example", "core", "1.2.3-RC1",
				"runtime", "jar", null, new MavenCoordinate("org.example", "core", "1.2.3-RC1"), null));
	}

	@ParameterizedTest
	@CsvSource(delimiter = '|', textBlock = """
			<version>latest</version> | NON_EXACT_VERSION
			<version>RELEASE</version> | NON_EXACT_VERSION
			<version>[1.0,2.0)</version> | NON_EXACT_VERSION
			<version>1.0-SNAPSHOT</version> | NON_EXACT_VERSION
			<version>1.*</version> | NON_EXACT_VERSION
			<version>1.+</version> | NON_EXACT_VERSION
			<version>$&#123;library.version}</version> | PROPERTY_VERSION
			<version/> | MISSING_VERSION
			<scope>test</scope> | MISSING_VERSION
			<version>1</version><classifier>tests</classifier> | UNSUPPORTED_ARTIFACT
			<version>1</version><type>pom</type><scope>import</scope> | UNSUPPORTED_ARTIFACT
			<version>1</version><scope>system</scope><systemPath>ignored.jar</systemPath> | UNSUPPORTED_ARTIFACT
			<version>1</version><version>2</version> | INVALID_DECLARATION
			<version>1<extension/></version> | INVALID_DECLARATION
			""")
	void surfacesUnsupportedDeclarations(String fields, UnresolvedReason reason) throws Exception {
		write(project("<dependency><groupId>org.example</groupId><artifactId>db</artifactId>" + fields + "</dependency>"));
		assertThat(reader.read(root).declarations()).singleElement().satisfies(declaration -> {
			assertThat(declaration.coordinate()).isNull();
			assertThat(declaration.unresolvedReason()).isEqualTo(reason);
		});
	}

	@Test
	void rejectsCoordinatesThatAreNotMavenIdentifiers() throws Exception {
		write(project("<dependency><groupId>../other</groupId><artifactId>db</artifactId><version>1</version></dependency>"));
		assertThat(reader.read(root).declarations()).extracting(Declaration::unresolvedReason)
			.containsExactly(UnresolvedReason.INVALID_COORDINATE);
	}

	@ParameterizedTest
	@ValueSource(strings = {
		"<!DOCTYPE project SYSTEM 'file:///not-read'><project/>",
		"<!DOCTYPE project [<!ENTITY expansion 'local'>]><project>&expansion;</project>",
		"<project xmlns:xi='http://www.w3.org/2001/XInclude'><xi:include href='file:///not-read'/></project>",
		"<project xmlns='urn:not-maven'/>",
		"<project><dependencies>",
		"<not-maven/>"
	})
	void rejectsUnsafeOrInvalidXml(String xml) throws Exception {
		write(xml);
		expectProblem(Problem.POM_INVALID);
	}

	@Test
	void schemaLocationIsInertAndNeverNeededToParse() throws Exception {
		write("""
				<project xmlns="http://maven.apache.org/POM/4.0.0"
				    xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"
				    xsi:schemaLocation="http://maven.apache.org/POM/4.0.0 file:///missing.xsd"/>
				""");
		assertThat(reader.read(root).declarations()).isEmpty();
	}

	@Test
	void rejectsOverlongInput() throws Exception {
		write(" ".repeat(MavenPomDependencyReader.MAX_BYTES + 1));
		expectProblem(Problem.POM_LIMIT);
	}

	@Test
	void rejectsExcessiveNesting() throws Exception {
		write("<project>" + "<x>".repeat(MavenPomDependencyReader.MAX_DEPTH)
				+ "</x>".repeat(MavenPomDependencyReader.MAX_DEPTH) + "</project>");
		expectProblem(Problem.POM_LIMIT);
	}

	@Test
	void rejectsExcessiveDeclarationsAndText() throws Exception {
		write(project(dependency("core", "1").repeat(MavenPomDependencyReader.MAX_DECLARATIONS + 1)));
		expectProblem(Problem.POM_LIMIT);
		write(project(dependency("core", "1".repeat(257))));
		expectProblem(Problem.POM_LIMIT);
	}

	@Test
	void rejectsASymbolicLinkOrNonregularPom() throws Exception {
		Path snapshot = Files.createDirectory(root.resolve("snapshot"));
		Path outside = Files.writeString(root.resolve("outside.xml"), "<project/>");
		Path pom = snapshot.resolve("pom.xml");
		try {
			Files.createSymbolicLink(pom, outside);
		}
		catch (FileSystemException | UnsupportedOperationException ex) {
			// Unprivileged Windows hosts can still exercise the nonregular path guard.
			Files.createDirectory(pom);
		}
		assertThatThrownBy(() -> reader.read(snapshot)).isInstanceOfSatisfying(PomException.class,
				failure -> assertThat(failure.problem()).isEqualTo(Problem.POM_UNSAFE_PATH));
	}

	@Test
	void reportsMissingPomSeparately() {
		expectProblem(Problem.POM_MISSING);
	}

	private void expectProblem(Problem expected) {
		assertThatThrownBy(() -> reader.read(root)).isInstanceOfSatisfying(PomException.class,
				failure -> assertThat(failure.problem()).isEqualTo(expected));
	}

	private void write(String content) throws IOException {
		Files.writeString(root.resolve("pom.xml"), content);
	}

	private static byte[] fixture(String name) throws IOException {
		try (var input = MavenPomDependencyReaderTest.class.getResourceAsStream("/maven/managed-versions/" + name)) {
			return input.readAllBytes();
		}
	}

	static String project(String declarations) {
		return "<project><dependencies>" + declarations + "</dependencies></project>";
	}

	static String dependency(String artifact, String version) {
		return "<dependency><groupId>org.example</groupId><artifactId>" + artifact + "</artifactId><version>"
				+ version + "</version></dependency>";
	}
}
