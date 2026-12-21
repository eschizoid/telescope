plugins {
    `java-library`
    `maven-publish`
    signing
    jacoco
}

description = "telescope-quarkus-deployment — the build steps of the telescope Quarkus extension"

base {
    archivesName = "telescope-quarkus-deployment"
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
    options.compilerArgs.addAll(listOf("-Xlint:all,-processing,-options,-serial", "-parameters"))
}

// Every warning fails the build steps' compilation, a deprecated Quarkus API among them, so none is
// used. Two sources of warnings lie outside this module's code: the MicroProfile OpenAPI class files
// carry an annotation whose class is not on the class path (`classfile`), and the extension
// processor warns that a Gradle build gives it no Maven coordinates to document configuration
// under, which `generateDoc=false` skips; the module declares no configuration to document.
tasks.compileJava {
    options.compilerArgs.addAll(listOf("-Xlint:-classfile", "-AgenerateDoc=false", "-Werror"))
}

tasks.withType<Javadoc>().configureEach {
    (options as StandardJavadocDocletOptions).apply {
        addStringOption("Xdoclint:all,-missing", "-quiet")
    }
}

// The build steps run inside the Quarkus applications :telescope-quarkus-tests and
// :telescope-quarkus-jackson-tests boot, so their coverage is those modules' test execution data.
tasks.jacocoTestReport {
    dependsOn(":telescope-quarkus-tests:test", ":telescope-quarkus-jackson-tests:test")
    executionData(
        rootProject.file("quarkus/tests/build/jacoco/test.exec"),
        rootProject.file("quarkus/jackson-tests/build/jacoco/test.exec"),
    )
    reports {
        csv.required.set(true)
        xml.required.set(true)
        html.required.set(true)
    }
}

val quarkusVersion = "4.0.2.1"

dependencies {
    api(project(":quarkus"))
    api(platform("io.quarkus.platform:quarkus-bom:$quarkusVersion"))
    api("io.quarkus:quarkus-arc-deployment")
    implementation("io.quarkus:quarkus-rest-spi-deployment")
    // The build item that adds an OASFilter to the SmallRye OpenAPI document. Only the SmallRye
    // OpenAPI extension consumes it, so an application without that extension never runs the step
    // that produces it.
    implementation("io.quarkus:quarkus-smallrye-openapi-spi")
    annotationProcessor(platform("io.quarkus.platform:quarkus-bom:$quarkusVersion"))
    annotationProcessor("io.quarkus:quarkus-extension-processor")
}

publishing {
    publications {
        create<MavenPublication>("maven") {
            groupId = "io.github.eschizoid"
            artifactId = "telescope-quarkus-deployment"
            from(components["java"])

            pom {
                name.set("telescope-quarkus-deployment")
                description.set(
                    "The build steps of the telescope Quarkus extension: mapped request and response bodies on Quarkus REST."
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
