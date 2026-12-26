plugins {
    `java-library`
    `maven-publish`
    signing
    jacoco
}

description = "Telescope maps Java objects into other Java objects: requests, entities, DTOs, events. This module adds typed paths for classes Lombok writes with @Data, @Value and @Builder."

base {
    archivesName = "telescope-lombok"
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

tasks.withType<JavaCompile>().configureEach {
    options.release = 21
    options.encoding = "UTF-8"
    options.compilerArgs.addAll(listOf("-Xlint:all,-processing,-options", "-parameters"))
}


tasks.withType<Test>().configureEach {
    useJUnitPlatform()
    testLogging {
        events("passed", "failed", "skipped")
    }
    // The annotation-processor path the fixtures compile with, for tests that recompile a fixture
    // with the processors in a different order.
    val processorPath: FileCollection = configurations.getByName("testAnnotationProcessor")
    inputs.files(processorPath)
    jvmArgumentProviders.add(CommandLineArgumentProvider {
        listOf("-Dtelescope.test.processorPath=" + processorPath.asPath)
    })
}

tasks.jacocoTestReport {
    reports {
        csv.required.set(true)
        xml.required.set(true)
        html.required.set(true)
    }
}

tasks.withType<Javadoc>().configureEach {
    (options as StandardJavadocDocletOptions).apply {
        addStringOption("Xdoclint:all,-missing", "-quiet")
    }
}

dependencies {
    api(project(":codegen"))
    api(project(":core"))

    testImplementation(project(":core"))
    testImplementation(project(":codegen"))
    testImplementation(testFixtures(project(":codegen")))
    testImplementation(platform(libs.junitBom))
    testImplementation(libs.junitJupiter)
    testRuntimeOnly(libs.junitPlatformLauncher)
    // Lombok jar carries the @Data/@Value/@Builder annotation classes alongside the AST-patching
    // processor. testImplementation puts the annotation classes on both the compile classpath (for
    // the file-based fixtures in fixtures/) and the test runtime classpath (so the in-memory
    // ProcessorHarness can resolve `lombok.Data` via `Elements#getTypeElement`). The Lombok
    // processor itself only fires when listed under testAnnotationProcessor below.
    testImplementation(libs.lombok)
    testAnnotationProcessor(libs.lombok)
    testAnnotationProcessor(project(":core"))
    testAnnotationProcessor(project(":codegen"))
    testAnnotationProcessor(files(tasks.named("jar")))
}

publishing {
    publications {
        create<MavenPublication>("maven") {
            groupId = "io.github.eschizoid"
            artifactId = "telescope-lombok"
            from(components["java"])

            pom {
                name.set("telescope-lombok")
                description.set("Telescope maps Java objects into other Java objects: requests, entities, DTOs, events. This module adds typed paths for classes Lombok writes with @Data, @Value and @Builder.")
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
