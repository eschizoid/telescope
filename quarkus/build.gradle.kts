import org.jboss.jandex.Indexer
import org.jboss.jandex.IndexWriter

buildscript {
    repositories {
        mavenCentral()
    }
    dependencies {
        // Runs in the build script's classpath so the custom `jandex` task below can call the
        // smallrye Indexer directly. The kordamp `org.kordamp.gradle.jandex` plugin (2.1.0) is
        // incompatible with Gradle's configuration cache — it serializes a SourceSet field on the
        // task, which CC rejects. Replacing the plugin with a one-shot custom task keeps CC happy
        // and produces a bit-identical META-INF/jandex.idx.
        classpath("io.smallrye:jandex:3.6.1")
    }
}

plugins {
    `java-library`
    `maven-publish`
    signing
    jacoco
}

description = "telescope-quarkus — Quarkus CDI extension + Mapper<A,B> bean registry for telescope"

base {
    archivesName = "telescope-quarkus"
}

repositories {
    mavenCentral()
}

java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(25)
    }
    withSourcesJar()
    withJavadocJar()
}

val javaRelease = 21

tasks.withType<JavaCompile>().configureEach {
    options.release = javaRelease
    options.encoding = "UTF-8"
    options.compilerArgs.addAll(listOf("-Xlint:all,-processing,-options", "-parameters"))
}

// The Quarkus REST and Hibernate Validator jars carry no module name, so Gradle puts them on the
// class path. The classes of the mapped REST bodies compile against them by reading the unnamed
// module; a Quarkus application runs on the class path, where the module descriptor is not read.
// Every warning fails the runtime's compilation, a deprecated Quarkus API among them, so none is
// used. The one warning left out is `requires-automatic`: quarkus-core, which holds the startup
// event, names no module of its own.
tasks.compileJava {
    options.compilerArgs.addAll(
        listOf(
            "--add-reads",
            "io.github.eschizoid.telescope.quarkus=ALL-UNNAMED",
            "-Xlint:-requires-automatic",
            "-Werror",
        )
    )
}

// The runtime jar's extension descriptor names the deployment artifact, which Quarkus resolves at
// build time to run the build steps of the mapped REST bodies. Inside this build, the Quarkus
// application plugin finds the deployment project instead through an extension named
// quarkusExtension, read by these getter names. The Quarkus extension plugin that adds both cannot
// be stored in the configuration cache, so this build declares them itself.
interface LocalQuarkusExtension {
    val deploymentModule: Property<String>
    val conditionalDependencies: ListProperty<String>
    val conditionalDevDependencies: ListProperty<String>
    val dependencyConditions: ListProperty<String>
}

extensions.create<LocalQuarkusExtension>("quarkusExtension").deploymentModule.set(":telescope-quarkus-deployment")

val extensionDescriptorDir: Provider<Directory> = layout.buildDirectory.dir("generated/extension-descriptor")

val extensionDescriptor by tasks.registering {
    description = "Generate META-INF/quarkus-extension.properties naming the deployment artifact"
    group = "build"

    val coordinates = "io.github.eschizoid:telescope-quarkus-deployment:${project.version}"
    val descriptor: Provider<RegularFile> =
        extensionDescriptorDir.map { it.file("META-INF/quarkus-extension.properties") }
    inputs.property("coordinates", coordinates)
    outputs.file(descriptor)

    doLast {
        val out = descriptor.get().asFile
        out.parentFile.mkdirs()
        out.writeText("deployment-artifact=" + coordinates.replace(":", "\\:") + "\n")
    }
}

tasks.jar {
    dependsOn(extensionDescriptor)
    from(extensionDescriptorDir)
}

// Dev mode's Dev UI reads each extension's coordinates from the artifact key of its
// META-INF/quarkus-extension.yaml, and logs an error for a descriptor without one.
tasks.processResources {
    val artifact = "io.github.eschizoid:telescope-quarkus:${project.version}"
    inputs.property("artifact", artifact)
    filesMatching("META-INF/quarkus-extension.yaml") {
        filter { line -> line.replace("\${artifact}", artifact) }
    }
}

// Telescope-quarkus is also consumable as a JPMS module via Automatic-Module-Name for downstream
// projects that bring their own non-modular transitive graph; the strict module-info.java published
// in this artifact still wins for consumers on a clean modular classpath.
tasks.jar {
    manifest {
        attributes(mapOf("Automatic-Module-Name" to "io.github.eschizoid.telescope.quarkus"))
    }
}

tasks.withType<Test>().configureEach {
    useJUnitPlatform()
    testLogging {
        events("passed", "failed", "skipped")
    }
}

// Custom CC-compatible Jandex indexer. Walks the main compileJava output and writes
// META-INF/jandex.idx into a generated-resources directory that the runtime jar task injects
// directly — not wired through the main resources SourceSet, so the sources jar (from
// `withSourcesJar()`) stays clean. The kordamp plugin replaced here (org.kordamp.gradle.jandex
// 2.1.0) is incompatible with Gradle's configuration cache; this 30-line replacement is fully
// CC-compatible and produces the same META-INF/jandex.idx layout in the published jar.
val jandexOutputDir: Provider<Directory> = layout.buildDirectory.dir("generated/jandex")

val jandex by tasks.registering {
    description = "Generate META-INF/jandex.idx for the main classes"
    group = "build"

    val classesDir: Provider<Directory> = layout.buildDirectory.dir("classes/java/main")
    val indexFile: Provider<RegularFile> = jandexOutputDir.map { it.file("META-INF/jandex.idx") }

    inputs.dir(classesDir).withPathSensitivity(PathSensitivity.RELATIVE)
    outputs.file(indexFile)
    dependsOn("compileJava")

    doLast {
        val indexer = Indexer()
        classesDir.get().asFileTree
            .matching { include("**/*.class") }
            .forEach { classFile ->
                classFile.inputStream().use { input -> indexer.index(input) }
            }
        val out = indexFile.get().asFile
        out.parentFile.mkdirs()
        out.outputStream().use { os -> IndexWriter(os).write(indexer.complete()) }
    }
}

tasks.jar {
    dependsOn(jandex)
    from(jandexOutputDir)
}

tasks.jacocoTestReport {
    // jandex writes META-INF/jandex.idx into the main resources output, which is also a
    // jacocoTestReport classpath input. Gradle's strict task validation refuses to assume the
    // order — declare it explicitly.
    mustRunAfter(jandex)
    // The mapped REST bodies and the Jackson customizer run inside the Quarkus applications
    // :telescope-quarkus-tests and :telescope-quarkus-jackson-tests boot, so those modules' test
    // execution data counts toward this module's classes too.
    dependsOn(":telescope-quarkus-tests:test", ":telescope-quarkus-jackson-tests:test")
    executionData(file("tests/build/jacoco/test.exec"), file("jackson-tests/build/jacoco/test.exec"))
    reports {
        csv.required.set(true)
        xml.required.set(true)
        html.required.set(true)
    }
}

tasks.withType<Javadoc>().configureEach {
    mustRunAfter(jandex)
    (options as StandardJavadocDocletOptions).apply {
        addStringOption("Xdoclint:all,-missing", "-quiet")
        addStringOption("-add-reads", "io.github.eschizoid.telescope.quarkus=ALL-UNNAMED")
    }
}

val quarkusVersion = "4.0.2.1"

dependencies {
    api(project(":core"))
    api(platform("io.quarkus.platform:quarkus-bom:$quarkusVersion"))
    // telescope-jpa registers itself through core's ServiceLoader SPIs and stays inactive unless
    // jakarta.persistence is on the class path, so an application with JPA gets it with no setup. It is
    // on the compile class path too, where the processor reads which properties it generates.
    api(project(":jpa"))
    api("io.quarkus:quarkus-arc")
    // Mapped REST bodies: present only in an application that uses Quarkus REST, and validated
    // only in one that uses Hibernate Validator.
    compileOnly("io.quarkus:quarkus-rest")
    compileOnly("io.quarkus:quarkus-hibernate-validator")
    // A mapped response is mapped inside the transaction of the method returning it, only in an
    // application that uses transactions.
    compileOnly("io.quarkus:quarkus-narayana-jta")
    // A stale edit is answered with 409 in an application holding the persistence API, which the
    // exception telescope-jpa refuses one with extends.
    compileOnly(libs.jakartaPersistenceApi)
    // The Jackson module: installed only in an application that holds telescope-jackson and the
    // Quarkus Jackson extension.
    compileOnly(project(":jackson"))
    compileOnly("io.quarkus:quarkus-jackson")

    testImplementation(platform(libs.junitBom))
    testImplementation(libs.junitJupiter)
    testRuntimeOnly(libs.junitPlatformLauncher)
    testImplementation("org.assertj:assertj-core:3.27.7")
    testImplementation("io.quarkus:quarkus-junit-component")
}

publishing {
    publications {
        create<MavenPublication>("maven") {
            groupId = "io.github.eschizoid"
            artifactId = "telescope-quarkus"
            from(components["java"])

            pom {
                name.set("telescope-quarkus")
                description.set(
                    "Quarkus CDI extension + Mapper<A,B> bean registry for the telescope optics DSL."
                )
                url.set("https://github.com/eschizoid/telescope")
                inceptionYear.set("2026")

                licenses {
                    license {
                        name.set("Apache-2.0")
                        url.set("https://www.apache.org/licenses/LICENSE-2.0")
                    }
                }
                developers {
                    developer {
                        id.set("eschizoid")
                        name.set("Mariano Gonzalez")
                        email.set("mariano.gonzalez.mx@gmail.com")
                    }
                }
                scm {
                    connection.set("scm:git:git@github.com:eschizoid/telescope.git")
                    developerConnection.set("scm:git:git@github.com:eschizoid/telescope.git")
                    url.set("https://github.com/eschizoid/telescope")
                }
            }
        }
    }
    repositories {
        maven {
            url = uri(layout.buildDirectory.dir("staging-deploy"))
        }
    }
}

signing {
    val signingKey =
        System.getenv("JRELEASER_GPG_SECRET_KEY") ?: project.properties["signing.secretKey"]?.toString()
    val signingPassword =
        System.getenv("JRELEASER_GPG_PASSPHRASE") ?: project.properties["signing.password"]?.toString()
    isRequired = signingKey != null && signingPassword != null
    if (signingKey != null && signingPassword != null) useInMemoryPgpKeys(signingKey, signingPassword)
    sign(publishing.publications["maven"])
}

// A consumer that depends on the starter alone: the README's entities and edit mappers, compiled with the processor
// against the class path the starter's published dependencies give a consumer. Compiling them is the check that the
// generated identifiers and the back-reference need no row there, which takes telescope-jpa at compile time.
val consumer by sourceSets.creating {
    // The same sources as the Spring starter's consumer, so both starters are held to one hero; the
    // README's controller, service and repository are Spring ones, which only the Spring starter's
    // consumer compiles.
    val springConsumer = rootProject.file("spring-boot-starter/src/consumer/java")
    val springOnly = setOf("OrderController.java", "OrderService.java", "OrderRepository.java")
    java.srcDir(springConsumer)
    java.exclude { it.file.startsWith(springConsumer) && it.name in springOnly }
    // The README's Quarkus repository, service and resource, in place of the Spring ones.
    java.srcDir("src/consumer/java")
}

dependencies {
    "consumerImplementation"(project(path))
    "consumerCompileOnly"(libs.jakartaPersistenceApi)
    "consumerCompileOnly"(platform("io.quarkus.platform:quarkus-bom:$quarkusVersion"))
    "consumerCompileOnly"("jakarta.validation:jakarta.validation-api")
    "consumerCompileOnly"("io.quarkus:quarkus-hibernate-orm-panache")
    "consumerCompileOnly"("io.quarkus:quarkus-rest")
    "consumerCompileOnly"("io.quarkus:quarkus-narayana-jta")
    "consumerCompileOnly"(libs.lombok)
    "consumerAnnotationProcessor"(libs.lombok)
    "consumerAnnotationProcessor"(project(":codegen"))
}

tasks.named("check") { dependsOn(tasks.named("compileConsumerJava")) }

// In dev and test mode Quarkus loads a reloadable dependency in a child of the class loader that
// holds the extension, so the extension's classes cannot see it. Its Gradle plugin marks a local
// project reloadable unless the first path from the application to it runs through an extension, so
// inside this build an application reaches every telescope project through this extension first:
// it declares the extension before any other dependency, and one that holds telescope-jackson takes
// the extension through this variant, which carries telescope-jackson beneath it. Published jars are
// never reloadable, so a consumer of the published artifacts needs neither, and the variant is not
// published.
val withJackson = configurations.dependencyScope("withJackson")

configurations.consumable("jacksonRuntimeElements") {
    extendsFrom(configurations.implementation.get(), configurations.runtimeOnly.get(), withJackson.get())
    attributes {
        attribute(Usage.USAGE_ATTRIBUTE, objects.named(Usage.JAVA_RUNTIME))
        attribute(Category.CATEGORY_ATTRIBUTE, objects.named(Category.LIBRARY))
        attribute(LibraryElements.LIBRARY_ELEMENTS_ATTRIBUTE, objects.named(LibraryElements.JAR))
        attribute(Bundling.BUNDLING_ATTRIBUTE, objects.named(Bundling.EXTERNAL))
        attribute(TargetJvmEnvironment.TARGET_JVM_ENVIRONMENT_ATTRIBUTE, objects.named(TargetJvmEnvironment.STANDARD_JVM))
        attribute(TargetJvmVersion.TARGET_JVM_VERSION_ATTRIBUTE, javaRelease)
    }
    outgoing {
        capability("io.github.eschizoid:telescope-quarkus-with-jackson:${project.version}")
        artifact(tasks.jar)
    }
}

dependencies {
    "withJackson"(project(":jackson"))
}
