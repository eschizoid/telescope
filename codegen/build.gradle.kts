plugins {
    `java-library`
    `java-test-fixtures`
    `maven-publish`
    signing
    jacoco
}

description = "telescope-codegen — @Focus / @BeanFocus / @Bridge annotation processors that emit typed <X>Telescope navigators for reflection-free deep navigation"

base {
    archivesName = "telescope-codegen"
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
    // -Werror because one of these warnings earns its keep here: a javadoc block left above the
    // wrong member after an insertion is reported as dangling, and that is the only automatic
    // signal for a comment that has drifted off the thing it documents. Advisory, it scrolls past.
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
    options.compilerArgs.addAll(listOf("-Xlint:all,-processing,-options", "-parameters", "-Werror"))
}

tasks.withType<Test>().configureEach {
    useJUnitPlatform()
    // EntityGuideTest reads the entity guide, so an edit to it alone has to rerun the tests rather
    // than take their outcome from the build cache.
    inputs.file(rootProject.file("docs/changing-an-entity.md")).withPathSensitivity(PathSensitivity.NONE)
    // RowMistakeErrorsTest holds javac's messages to the ones the conversion docs quote.
    inputs.file(rootProject.file("docs/type-conversion.md")).withPathSensitivity(PathSensitivity.NONE)
    // The test classes compile in the test JVM and write only to temporary directories and
    // in-memory databases of their own, so they can run in several JVMs at once. One unless
    // `-Ptelescope.codegenTestForks=N` asks for more: each fork is a JVM of its own, which a laptop
    // running other builds pays for in swap.
    maxParallelForks = providers.gradleProperty("telescope.codegenTestForks").map(String::toInt).getOrElse(1)
    // `-Ptelescope.chainColumnPin` has the chain column write the refusal texts it meets into the
    // file that pins them, in place of holding the paths to it.
    if (providers.gradleProperty("telescope.chainColumnPin").isPresent) {
        systemProperty(
            "telescope.chainColumn.pin",
            file("src/test/resources/io/github/eschizoid/telescope/codegen/chain-column-refusals.txt").absolutePath,
        )
    }
    testLogging {
        events("passed", "failed", "skipped")
    }
}

// The runtime path of a chain builds its accessors as MethodHandle closures inside a native image,
// where NativeImage.IN_IMAGE reads the JDK's imagecode property, and as LambdaMetafactory classes
// everywhere else. The chain column and the laws judge a chain's runtime answer against what it
// owes, so running them with the property set holds that substrate to the same answers. Only
// these classes run here; the rest of the suite judges the processor, which no image runs.
val imageTest by tasks.registering(Test::class) {
    description = "Runs the chain column and the laws on the MethodHandle accessor substrate a native image uses."
    group = "verification"
    testClassesDirs = sourceSets["test"].output.classesDirs
    classpath = sourceSets["test"].runtimeClasspath
    systemProperty("org.graalvm.nativeimage.imagecode", "runtime")
    filter {
        includeTestsMatching("*.LawsTest")
        includeTestsMatching("*.ChainColumn*Test")
    }
}

// The back-reference tests again with telescope-jpa off the class path, where no declaration names
// a back-reference and only an owner's adder and remover tie an element to it.
val testWithoutJpa by tasks.registering(Test::class) {
    description = "Runs the back-reference tests with telescope-jpa off the class path."
    group = "verification"
    testClassesDirs = sourceSets["test"].output.classesDirs
    classpath = sourceSets["test"].runtimeClasspath.filter { !it.path.contains("${File.separator}jpa${File.separator}build${File.separator}") }
    filter { includeTestsMatching("*BackReferenceTest") }
}

tasks.named("check") {
    dependsOn(imageTest, testWithoutJpa)
}

tasks.jacocoTestReport {
    // The cross-path tests compile generated bridges and run them through core: the edit mapper a
    // generated bridge's field holds, the runtime mapper each one is compared against, and the
    // runtime check of a mapAll chain, whose decisions live in the shared pairing spec. A report
    // covers only the classes it lists, so those core and internal classes are listed here too,
    // and the lines these tests execute count toward them beside the :core and :internal reports'.
    val core = project(":core")
    val internal = project(":internal")
    dependsOn(":core:classes", ":internal:classes")
    classDirectories.from(
        core.layout.buildDirectory.dir("classes/java/main").map { dir ->
            fileTree(dir) {
                include(
                    "io/github/eschizoid/telescope/DeepMap*.class",
                    "io/github/eschizoid/telescope/EditTargets*.class",
                    "io/github/eschizoid/telescope/EditReferences*.class",
                    "io/github/eschizoid/telescope/EditRegistry*.class",
                    "io/github/eschizoid/telescope/PathWrites*.class",
                    "io/github/eschizoid/telescope/conversion/TwoWayMapper*.class",
                    "io/github/eschizoid/telescope/conversion/EditMapper*.class",
                    "io/github/eschizoid/telescope/MapChain*.class",
                    "io/github/eschizoid/telescope/RuntimePaths*.class",
                    "io/github/eschizoid/telescope/TelescopeFixups*.class",
                )
            }
        },
        internal.layout.buildDirectory.dir("classes/java/main").map { dir ->
            fileTree(dir) {
                include(
                    "io/github/eschizoid/telescope/internal/pairing/ReadsAll*.class",
                    "io/github/eschizoid/telescope/internal/pairing/ChainRules*.class",
                    "io/github/eschizoid/telescope/internal/pairing/ChainWording*.class",
                    "io/github/eschizoid/telescope/internal/pairing/ExceptRules*.class",
                    "io/github/eschizoid/telescope/internal/pairing/ReflectionProps*.class",
                )
            }
        },
    )
    sourceDirectories.from(core.file("src/main/java"), internal.file("src/main/java"))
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
    // MapperVerifierProcessor executes PairingRules at annotation-processing runtime. The classes
    // arrive transitively through :core's api scope today, but the verifier's dependency is direct
    // — declared explicitly so a future :core scope change can't silently break the processor path.
    implementation(project(":internal"))

    testImplementation(project(":core"))
    // The @FromJson tests compare the generated binder with telescope-jackson's runtime one, over
    // sources that carry Jackson's annotations.
    testImplementation(project(":jackson"))
    testImplementation(libs.jacksonDatabind)
    // The cross-path corpus holds both paths to telescope-jpa's merge of a collection of entities,
    // over sources that carry the persistence annotations, with the module's policy registered.
    testImplementation(libs.jakartaPersistenceApi)
    testRuntimeOnly(project(":jpa"))
    // EntityGuideTest persists the entity guide's order through each path and counts the statements.
    testImplementation(libs.hibernateCore)
    testRuntimeOnly(libs.h2)
    testImplementation(platform(libs.junitBom))
    testImplementation(libs.junitJupiter)
    testRuntimeOnly(libs.junitPlatformLauncher)
}

publishing {
    publications {
        create<MavenPublication>("maven") {
            groupId = "io.github.eschizoid"
            artifactId = "telescope-codegen"
            from(components["java"])

            pom {
                name.set("telescope-codegen")
                description.set("Compile-time codegen for telescope — @Focus / @BeanFocus / @Bridge annotation processors that emit typed <X>Telescope navigators for reflection-free deep navigation.")
                url.set("https://github.com/eschizoid/telescope")
                inceptionYear.set("2025")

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
