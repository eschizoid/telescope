plugins {
    `java-library`
    `maven-publish`
    signing
    jacoco
}

description = "Telescope maps Java objects into other Java objects: requests, entities, DTOs, events. This module reads JSON straight into a type, at run time or through code @FromJson generates."

base {
    archivesName = "telescope-jackson"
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
    options.compilerArgs.addAll(listOf("-Xlint:all,-processing,-options", "-Werror", "-parameters"))
}

tasks.named<JavaCompile>("compileTestJava") {
    options.compilerArgs.remove("-Werror")
}

tasks.withType<Test>().configureEach {
    useJUnitPlatform()
}

// The binder builds records and beans through the substrate's accessors, which branch to a
// MethodHandle closure inside a native image. NativeImage.IN_IMAGE reads the JDK's imagecode
// property, so setting it runs the same assertions on the accessor substrate an image uses.
val imageTest by tasks.registering(Test::class) {
    description = "Runs the test suite on the MethodHandle accessor substrate a native image uses."
    group = "verification"
    testClassesDirs = sourceSets["test"].output.classesDirs
    classpath = sourceSets["test"].runtimeClasspath
    systemProperty("org.graalvm.nativeimage.imagecode", "runtime")
}

// The oldest Jackson 3 the module runs on: the release the Quarkus platform BOM telescope-quarkus
// builds against pins, which an application on that platform gets. The module compiles against
// libs.jackson; this task runs the same suite with every tools.jackson.core artifact at this
// version, and JacksonVersionTest checks that it does.
val oldestJackson = "3.1.8"

val oldestJacksonRuntimeClasspath: Configuration by configurations.creating {
    extendsFrom(configurations["testRuntimeClasspath"])
    isCanBeConsumed = false
    resolutionStrategy.eachDependency {
        if (requested.group == "tools.jackson.core") useVersion(oldestJackson)
    }
}

val oldestJacksonTest by tasks.registering(Test::class) {
    description = "Runs the test suite on the oldest Jackson 3 the module supports."
    group = "verification"
    testClassesDirs = sourceSets["test"].output.classesDirs
    classpath = sourceSets["test"].output + sourceSets["main"].output + oldestJacksonRuntimeClasspath
    systemProperty("telescope.jackson.expected-version", oldestJackson)
}

// A named application module that reads JSON through a runtime binder and a generated one, with the jar, jackson-core
// and no databind on the module path.
val moduleSmoke by sourceSets.creating {
    compileClasspath += sourceSets.main.get().output + sourceSets.main.get().compileClasspath
}

dependencies {
    "moduleSmokeAnnotationProcessor"(project(":codegen"))
}

val moduleSmokeRun by tasks.registering(JavaExec::class) {
    description = "Reads JSON through the jar on the module path, without databind."
    group = "verification"
    classpath = files(tasks.jar) + moduleSmoke.output + configurations["runtimeClasspath"]
    mainModule = "telescope.jackson.smoke"
    mainClass = "io.github.eschizoid.telescope.jackson.smoke.ModuleSmoke"
    val marker = layout.buildDirectory.file("module-smoke/ok")
    outputs.file(marker)
    doLast { marker.get().asFile.writeText("ok") }
}

tasks.named("check") {
    dependsOn(imageTest, oldestJacksonTest, moduleSmokeRun)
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
    api(project(":core"))
    // The streaming parser the binder reads with. It is the whole of what the binder needs.
    api(libs.jacksonCore)
    // The binder reads @JsonProperty, @JsonAlias and @JsonIgnore by name; the module descriptor names
    // their module, which an application that annotates its types has already.
    compileOnly("com.fasterxml.jackson.core:jackson-annotations:2.23")

    testImplementation(platform(libs.junitBom))
    testImplementation(libs.junitJupiter)
    testRuntimeOnly(libs.junitPlatformLauncher)
    testImplementation(libs.jacksonDatabind)
    testAnnotationProcessor(project(":codegen"))
}

publishing {
    publications {
        create<MavenPublication>("maven") {
            groupId = "io.github.eschizoid"
            artifactId = "telescope-jackson"
            from(components["java"])

            pom {
                name.set("telescope-jackson")
                description.set("Telescope maps Java objects into other Java objects: requests, entities, DTOs, events. This module reads JSON straight into a type, at run time or through code @FromJson generates.")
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
