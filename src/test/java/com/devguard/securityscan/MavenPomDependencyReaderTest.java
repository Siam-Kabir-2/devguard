package com.devguard.securityscan;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.devguard.securityscan.MavenDependencies.Declaration;
import com.devguard.securityscan.MavenDependencies.UnresolvedReason;
import com.devguard.securityscan.MavenPomDependencyReader.PomException;
import com.devguard.securityscan.MavenPomDependencyReader.Problem;
import java.io.IOException;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class MavenPomDependencyReaderTest {

	@TempDir
	Path root;

	private final MavenPomDependencyReader reader = new MavenPomDependencyReader();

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

	static String project(String declarations) {
		return "<project><dependencies>" + declarations + "</dependencies></project>";
	}

	static String dependency(String artifact, String version) {
		return "<dependency><groupId>org.example</groupId><artifactId>" + artifact + "</artifactId><version>"
				+ version + "</version></dependency>";
	}
}
