plugins {
    `java-library`
    `maven-publish`
    signing
    jacoco
}

description = "Telescope maps Java objects into other Java objects: requests, entities, DTOs, events. This module holds what telescope-core is built on; depend on telescope-core, not on it."

base {
    archivesName = "telescope-internal"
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
    // -Xlint:-module suppresses the "qualified-export target module not found" warning that fires
    // because :core (io.github.eschizoid.telescope) requires :internal, not the other way around,
    // so javac compiling :internal can't see :core on the modulepath. Runtime resolution and
    // :core's own compile catch any actual export mistakes.
    //
    // `-Xlint:all` minus the categories that report on how javac was invoked rather than on the
    // code. `options` is not one `all` switches on -- it is on by default, and naming it here is
    // the only way off -- and it is the one that matters beside `-Werror`, because it fires on the
    // release level this file picks. The lowest release level javac still supports rises every few
    // versions and thereafter refuses anything below it outright, so on the day the lowest reaches the
    // level pinned above, this module stops compiling with a message about source levels and
    // nothing to fix in its source.
    //
    // The rest of `all` stays on, and stays an open set deliberately -- a toolchain bump finding a
    // category nobody had seen is the point of the flag. The root build checks that no module pairs
    // `-Werror` with an unsuppressed `options`, so adding the flag elsewhere cannot inherit this.
    options.compilerArgs.addAll(listOf("-Xlint:all,-processing,-module,-options", "-Werror", "-parameters"))
}

tasks.withType<Test>().configureEach {
    useJUnitPlatform()
    testLogging {
        events("passed", "failed", "skipped")
    }
}

// The accessor substrate a native image uses, run over this module's own suite. It matters here
// in particular: the allocator's public-lookup arm builds its supplier out of MethodHandle
// closures on either substrate, so the tests covering it most directly are the ones that would
// otherwise never run on the substrate they are about. See :core for the full reasoning.
val imageTest by tasks.registering(Test::class) {
    description = "Runs the test suite on the MethodHandle accessor substrate a native image uses."
    group = "verification"
    testClassesDirs = sourceSets["test"].output.classesDirs
    classpath = sourceSets["test"].runtimeClasspath
    systemProperty("org.graalvm.nativeimage.imagecode", "runtime")
}

tasks.named("check") {
    dependsOn(imageTest)
}

tasks.jacocoTestReport {
    // The accessor-substrate branches only one of the two runs takes (image or not) count too.
    executionData(imageTest.get())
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
    testImplementation(project(":core"))
    testAnnotationProcessor(project(":codegen"))

    testImplementation(platform(libs.junitBom))
    testImplementation(libs.junitJupiter)
    testRuntimeOnly(libs.junitPlatformLauncher)
}

publishing {
    publications {
        create<MavenPublication>("maven") {
            groupId = "io.github.eschizoid"
            artifactId = "telescope-internal"
            from(components["java"])

            pom {
                name.set("telescope-internal")
                description.set("Telescope maps Java objects into other Java objects: requests, entities, DTOs, events. This module holds what telescope-core is built on; depend on telescope-core, not on it.")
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
