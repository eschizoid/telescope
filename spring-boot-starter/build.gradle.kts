plugins {
    `java-library`
    `maven-publish`
    signing
    jacoco
}

description = "telescope-spring-boot-starter — Spring Boot 4 autoconfig + Mapper<A,B> bean registry for telescope"

base {
    archivesName = "telescope-spring-boot-starter"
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

val springBootVersion = "4.2.0"
val springdocVersion = "3.2.1"

dependencies {
    api(project(":core"))
    api("org.springframework.boot:spring-boot-autoconfigure:$springBootVersion")
    // telescope-jpa registers itself through core's ServiceLoader SPIs and stays inactive unless
    // jakarta.persistence is on the class path, so an application with JPA gets it with no setup. It is
    // on the compile class path too, where the processor reads which properties it generates.
    api(project(":jpa"))
    annotationProcessor("org.springframework.boot:spring-boot-configuration-processor:$springBootVersion")

    // Optional integrations: each is guarded by @ConditionalOnClass, so none reaches a consumer's classpath.
    compileOnly(platform("org.springframework.boot:spring-boot-dependencies:$springBootVersion"))
    compileOnly("org.springframework:spring-webmvc")
    compileOnly("org.springframework:spring-tx")
    compileOnly("jakarta.servlet:jakarta.servlet-api")
    compileOnly("org.springframework.data:spring-data-commons")
    // The exception telescope-jpa refuses a stale edit with extends the persistence API's own, which
    // the advice answering it compiles against; it is active only where that API is present.
    compileOnly(libs.jakartaPersistenceApi)
    compileOnly("org.springdoc:springdoc-openapi-starter-common:$springdocVersion")
    // telescope-jackson is the application's choice: with it and Jackson 3 databind on the class
    // path, the module is installed in Spring Boot's JsonMapper.
    compileOnly(project(":jackson"))
    compileOnly("tools.jackson.core:jackson-databind")

    testImplementation(platform(libs.junitBom))
    testImplementation(platform("org.springframework.boot:spring-boot-dependencies:$springBootVersion"))
    testImplementation(libs.junitJupiter)
    testRuntimeOnly(libs.junitPlatformLauncher)
    testImplementation("org.springframework.boot:spring-boot-starter-test:$springBootVersion")
    testImplementation("org.springframework.boot:spring-boot-starter-web:$springBootVersion")
    testImplementation("org.springframework.data:spring-data-commons")
    testImplementation("org.springframework.boot:spring-boot-starter-validation")
    testImplementation("org.springdoc:springdoc-openapi-starter-common:$springdocVersion")
    testImplementation("org.springdoc:springdoc-openapi-starter-webmvc-api:$springdocVersion")
    testImplementation("org.assertj:assertj-core:3.27.7")
    testImplementation(testFixtures(project(":codegen")))
    testImplementation(project(":jackson"))
    testAnnotationProcessor(project(":codegen"))
}

publishing {
    publications {
        create<MavenPublication>("maven") {
            groupId = "io.github.eschizoid"
            artifactId = "telescope-spring-boot-starter"
            from(components["java"])

            pom {
                name.set("telescope-spring-boot-starter")
                description.set(
                    "Spring Boot 4 autoconfig + Mapper<A,B> bean registry for the telescope optics DSL."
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

// A named application module that starts the web auto-configuration from the starter's jar, with every jar on the module
// path. The bare run has no Spring Data, springdoc or telescope-jackson; the full run adds all three, which loads the
// springdoc configuration, the Page shape and the Jackson module.
val moduleSmoke by sourceSets.creating {
    compileClasspath += sourceSets.main.get().output
}

dependencies {
    "moduleSmokeImplementation"(platform("org.springframework.boot:spring-boot-dependencies:$springBootVersion"))
    "moduleSmokeImplementation"(project(":core"))
    "moduleSmokeImplementation"("org.springframework.boot:spring-boot-autoconfigure")
    "moduleSmokeImplementation"("org.springframework:spring-webmvc")
    "moduleSmokeImplementation"("org.springframework:spring-test")
    "moduleSmokeImplementation"("jakarta.servlet:jakarta.servlet-api")
    "moduleSmokeImplementation"("tools.jackson.core:jackson-databind")
    "moduleSmokeCompileOnly"("org.springframework.data:spring-data-commons")
    "moduleSmokeCompileOnly"("org.springdoc:springdoc-openapi-starter-common:$springdocVersion")
}

val moduleSmokeFull by configurations.creating {
    extendsFrom(configurations["moduleSmokeRuntimeClasspath"])
}

dependencies {
    moduleSmokeFull("org.springframework.data:spring-data-commons")
    moduleSmokeFull("org.springdoc:springdoc-openapi-starter-common:$springdocVersion")
    moduleSmokeFull(project(":jackson"))
}

fun JavaExec.moduleSmoke(mode: String, runtime: FileCollection) {
    group = "verification"
    javaLauncher = javaToolchains.launcherFor { languageVersion = JavaLanguageVersion.of(25) }
    classpath = files(tasks.jar) + moduleSmoke.output + runtime
    mainModule = "telescope.spring.smoke"
    mainClass = "io.github.eschizoid.telescope.spring.smoke.ModuleSmoke"
    args(mode)
    // Spring's jars are automatic modules, which declare no dependencies, so nothing pulls the named modules they load
    // (commons-logging among them) into the graph; the run adds every module on the path.
    jvmArgs("--add-modules", "ALL-MODULE-PATH")
    val marker = layout.buildDirectory.file("module-smoke/$mode.ok")
    outputs.file(marker)
    doLast { marker.get().asFile.writeText("ok") }
}

val moduleSmokeRun by tasks.registering(JavaExec::class) {
    description = "Serves mapped responses with the starter's jar on the module path, without Spring Data or springdoc."
    moduleSmoke("bare", configurations["moduleSmokeRuntimeClasspath"])
}

val moduleSmokeFullRun by tasks.registering(JavaExec::class) {
    description = "Serves mapped responses with the starter's jar on the module path, with Spring Data and springdoc."
    moduleSmoke("full", moduleSmokeFull)
}

tasks.named("check") { dependsOn(moduleSmokeRun, moduleSmokeFullRun) }

// The answer to a stale edit is registered only where the persistence API is on the class path, and the main suite runs
// without it, which is how it holds telescope-jpa's providers inactive. The suites that need the API run apart, on the
// main suite's classes with the API added.
val withJpa by sourceSets.creating {
    compileClasspath += sourceSets.test.get().output + sourceSets.test.get().compileClasspath
    runtimeClasspath += sourceSets.test.get().output + sourceSets.test.get().runtimeClasspath
}

dependencies {
    "withJpaImplementation"(libs.jakartaPersistenceApi)
    "withJpaAnnotationProcessor"(project(":codegen"))
}

val testWithJpa by tasks.registering(Test::class) {
    description = "Runs the suites that need the persistence API on the class path."
    group = "verification"
    testClassesDirs = withJpa.output.classesDirs
    classpath = withJpa.runtimeClasspath
}

tasks.named("check") { dependsOn(testWithJpa) }

tasks.jacocoTestReport {
    dependsOn(testWithJpa)
    executionData(testWithJpa.get())
}

// Mapped handlers that run in a transaction of their own, served over Hibernate and H2 with the persistence context closed
// once the transaction ends, so a response type that reads a lazy association reads it only if it is mapped inside it.
val withHibernate by sourceSets.creating {
    compileClasspath += sourceSets.test.get().compileClasspath
    runtimeClasspath += sourceSets.test.get().runtimeClasspath
}

dependencies {
    "withHibernateImplementation"(platform("org.springframework.boot:spring-boot-dependencies:$springBootVersion"))
    "withHibernateImplementation"("org.springframework.boot:spring-boot-starter-data-jpa")
    "withHibernateRuntimeOnly"(libs.h2)
    "withHibernateAnnotationProcessor"(project(":codegen"))
}

val testWithHibernate by tasks.registering(Test::class) {
    description = "Runs the transactional mapped handlers over Hibernate and H2."
    group = "verification"
    testClassesDirs = withHibernate.output.classesDirs
    classpath = withHibernate.runtimeClasspath
}

tasks.named("check") { dependsOn(testWithHibernate) }

tasks.jacocoTestReport {
    dependsOn(testWithHibernate)
    executionData(testWithHibernate.get())
}

// A consumer that depends on the starter alone: the README's entities, edit mappers and PATCH controller, compiled with
// the processor against the class path the starter's published dependencies give a consumer. Compiling them is the
// check that the generated identifiers, the version and the back-reference need no row there, which takes telescope-jpa
// at compile time, and that the controller compiles as the README writes it, with Lombok's constructor.
val consumer by sourceSets.creating

dependencies {
    "consumerImplementation"(project(path))
    "consumerCompileOnly"(libs.jakartaPersistenceApi)
    "consumerCompileOnly"(libs.lombok)
    "consumerCompileOnly"(platform("org.springframework.boot:spring-boot-dependencies:$springBootVersion"))
    "consumerCompileOnly"("org.springframework:spring-web")
    "consumerCompileOnly"("org.springframework:spring-context")
    "consumerCompileOnly"("org.springframework:spring-tx")
    "consumerCompileOnly"("org.springframework.data:spring-data-jpa")
    "consumerCompileOnly"("jakarta.validation:jakarta.validation-api")
    "consumerAnnotationProcessor"(libs.lombok)
    "consumerAnnotationProcessor"(project(":codegen"))
}

tasks.named("check") { dependsOn(tasks.named("compileConsumerJava")) }

// The README's order resource served by a real server over Hibernate and H2, from the consumer's own classes: each
// verb's response, and what a request writes read back in a transaction of its own. The same behaviour is held against
// the README's resource written by hand, in package byhand, which uses Lombok as the README does.
val consumerTest by sourceSets.creating {
    compileClasspath += consumer.output
    runtimeClasspath += consumer.output
}

dependencies {
    "consumerTestImplementation"(project(path))
    "consumerTestImplementation"(platform(libs.junitBom))
    "consumerTestImplementation"(platform("org.springframework.boot:spring-boot-dependencies:$springBootVersion"))
    "consumerTestImplementation"(libs.junitJupiter)
    "consumerTestRuntimeOnly"(libs.junitPlatformLauncher)
    "consumerTestImplementation"("org.springframework.boot:spring-boot-starter-test")
    "consumerTestImplementation"("org.springframework.boot:spring-boot-starter-web")
    "consumerTestImplementation"("org.springframework.boot:spring-boot-starter-data-jpa")
    "consumerTestImplementation"("org.springframework.boot:spring-boot-starter-validation")
    "consumerTestRuntimeOnly"(libs.h2)
    "consumerTestCompileOnly"(libs.lombok)
    "consumerTestAnnotationProcessor"(libs.lombok)
}

val testConsumer by tasks.registering(Test::class) {
    description = "Runs the README's order resource on a real server over Hibernate and H2."
    group = "verification"
    testClassesDirs = consumerTest.output.classesDirs
    classpath = consumerTest.runtimeClasspath
    // ReadmeExchangeTest reads the root README, so an edit to it alone has to rerun the tests rather
    // than take their outcome from the build cache.
    inputs.file(rootProject.file("README.md")).withPathSensitivity(PathSensitivity.NONE)
}

tasks.named("check") { dependsOn(testConsumer) }

tasks.jacocoTestReport {
    dependsOn(testConsumer)
    executionData(testConsumer.get())
}
