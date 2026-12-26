plugins {
    `java-library`
    `maven-publish`
    signing
    jacoco
}

description = "Telescope maps Java objects into other Java objects: requests, entities, DTOs, events. This starter makes every mapper field a Spring Boot 4 bean and answers telescope's refusals over HTTP."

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

val springBootVersion = "4.2.1"

dependencies {
    api(project(":core"))
    api("org.springframework.boot:spring-boot-autoconfigure:$springBootVersion")
    // telescope-jpa registers itself through core's ServiceLoader SPIs and stays inactive unless
    // jakarta.persistence is on the class path, so an application with JPA gets it with no setup. It is
    // on the compile class path too, where the processor reads which properties it generates.
    api(project(":jpa"))

    // Optional integrations: each is guarded by @ConditionalOnClass, so none reaches a consumer's classpath.
    compileOnly(platform("org.springframework.boot:spring-boot-dependencies:$springBootVersion"))
    compileOnly("org.springframework:spring-webmvc")
    compileOnly("jakarta.servlet:jakarta.servlet-api")
    // The exception telescope-jpa refuses a stale edit with extends the persistence API's own, which
    // the advice answering it compiles against; it is active only where that API is present.
    compileOnly(libs.jakartaPersistenceApi)

    testImplementation(platform(libs.junitBom))
    testImplementation(platform("org.springframework.boot:spring-boot-dependencies:$springBootVersion"))
    testImplementation(libs.junitJupiter)
    testRuntimeOnly(libs.junitPlatformLauncher)
    testImplementation("org.springframework.boot:spring-boot-starter-test:$springBootVersion")
    testImplementation("org.springframework.boot:spring-boot-starter-web:$springBootVersion")
    // RequireGeneratedTest loads every FailureAnalyzer Spring Boot lists, and one of them links against the
    // validation API.
    testImplementation("org.springframework.boot:spring-boot-starter-validation")
    testImplementation("org.assertj:assertj-core:3.27.7")
    testImplementation(testFixtures(project(":codegen")))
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
                description.set("Telescope maps Java objects into other Java objects: requests, entities, DTOs, events. This starter makes every mapper field a Spring Boot 4 bean and answers telescope's refusals over HTTP.")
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
// path.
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
}

val moduleSmokeRun by tasks.registering(JavaExec::class) {
    description = "Answers through the starter's jar on the module path."
    group = "verification"
    javaLauncher = javaToolchains.launcherFor { languageVersion = JavaLanguageVersion.of(25) }
    classpath = files(tasks.jar) + moduleSmoke.output + configurations["moduleSmokeRuntimeClasspath"]
    mainModule = "telescope.spring.smoke"
    mainClass = "io.github.eschizoid.telescope.spring.smoke.ModuleSmoke"
    // Spring's jars are automatic modules, which declare no dependencies, so nothing pulls the named modules they load
    // (commons-logging among them) into the graph; the run adds every module on the path.
    jvmArgs("--add-modules", "ALL-MODULE-PATH")
    val marker = layout.buildDirectory.file("module-smoke/ok")
    outputs.file(marker)
    doLast { marker.get().asFile.writeText("ok") }
}

tasks.named("check") { dependsOn(moduleSmokeRun) }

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

// Handlers that map an entity to a response, served over Hibernate and H2 with the persistence context closed once the
// transaction ends, so a response type that reads a lazy association reads it only if it is mapped inside it.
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
    description = "Runs the handlers that map an entity to a response over Hibernate and H2."
    group = "verification"
    testClassesDirs = withHibernate.output.classesDirs
    classpath = withHibernate.runtimeClasspath
}

tasks.named("check") { dependsOn(testWithHibernate) }

tasks.jacocoTestReport {
    dependsOn(testWithHibernate)
    executionData(testWithHibernate.get())
}

// A consumer that depends on the starter alone: the entity guide's entities, edit mappers and PATCH controller, compiled
// with the processor against the class path the starter's published dependencies give a consumer. Compiling them is the
// check that the generated identifiers, the version and the back-reference need no row there, which takes telescope-jpa
// at compile time, and that the controller compiles as the entity guide writes it, with Lombok's constructor.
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

// The entity guide's order resource served by a real server over Hibernate and H2, from the consumer's own classes:
// each verb's response, and what a request writes read back in a transaction of its own. The same behaviour is held
// against the entity guide's resource written by hand, in package byhand, which uses Lombok as the entity guide does.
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
    description = "Runs the entity guide's order resource on a real server over Hibernate and H2."
    group = "verification"
    testClassesDirs = consumerTest.output.classesDirs
    classpath = consumerTest.runtimeClasspath
    // EntityGuideExchangeTest reads the entity guide, so an edit to it alone has to rerun the tests
    // rather than take their outcome from the build cache.
    inputs.file(rootProject.file("docs/changing-an-entity.md")).withPathSensitivity(PathSensitivity.NONE)
}

tasks.named("check") { dependsOn(testConsumer) }

tasks.jacocoTestReport {
    dependsOn(testConsumer)
    executionData(testConsumer.get())
}

// The README's shop: chains with no annotation, compiled with the processor and Lombok against the starter alone, and a
// service that takes each chain's field as a bean of its generic type. The shop has source sets of its own because the
// starter binds every field whose rows call a service at startup, so an application holding the consumer's classes
// beside the shop's would need the shop's beans too.
val shop by sourceSets.creating

dependencies {
    "shopImplementation"(project(path))
    "shopCompileOnly"(libs.lombok)
    "shopCompileOnly"(platform("org.springframework.boot:spring-boot-dependencies:$springBootVersion"))
    "shopCompileOnly"("org.springframework:spring-context")
    "shopCompileOnly"("org.springframework:spring-tx")
    "shopAnnotationProcessor"(libs.lombok)
    "shopAnnotationProcessor"(project(":codegen"))
    // The migration guide's MapStruct mappers, compiled by MapStruct's processor in the same build as the chains.
    "shopImplementation"("org.mapstruct:mapstruct:1.6.3")
    "shopAnnotationProcessor"("org.mapstruct:mapstruct-processor:1.6.3")
}

// The shop run as a Spring Boot application, and the README, the mapping guide and the migration guide held to it: each
// Java block is the shop's code, and each error they show is the one the processor or a mapper gives for the change
// they describe.
val shopTest by sourceSets.creating {
    compileClasspath += shop.output
    runtimeClasspath += shop.output
}

dependencies {
    "shopTestImplementation"(project(path))
    "shopTestImplementation"(platform(libs.junitBom))
    "shopTestImplementation"(platform("org.springframework.boot:spring-boot-dependencies:$springBootVersion"))
    "shopTestImplementation"(libs.junitJupiter)
    "shopTestRuntimeOnly"(libs.junitPlatformLauncher)
    "shopTestImplementation"("org.springframework.boot:spring-boot-starter-test")
    "shopTestImplementation"("org.springframework.boot:spring-boot-starter-jdbc")
    // reads the JSON the README sends to an updater
    "shopTestImplementation"("tools.jackson.core:jackson-databind")
    "shopTestImplementation"(testFixtures(project(":codegen")))
    "shopTestImplementation"(project(":codegen"))
    "shopTestImplementation"("org.mapstruct:mapstruct:1.6.3")
    // compiles the README's MapStruct block, beside the shop's model, in the test that holds its claims
    "shopTestImplementation"("org.mapstruct:mapstruct-processor:1.6.3")
    "shopTestRuntimeOnly"(libs.h2)
}

val testShop by tasks.registering(Test::class) {
    description = "Runs the README's shop as a Spring Boot application and holds the README and its guides to it."
    group = "verification"
    testClassesDirs = shopTest.output.classesDirs
    classpath = shopTest.runtimeClasspath
    // The tests read the root README, the mapping guide and the migration guide, so an edit to one of them alone has to
    // rerun them rather than take their outcome from the build cache.
    inputs.file(rootProject.file("README.md")).withPathSensitivity(PathSensitivity.NONE)
    inputs.file(rootProject.file("docs/mapping.md")).withPathSensitivity(PathSensitivity.NONE)
    inputs.file(rootProject.file("docs/mapstruct-migration.md")).withPathSensitivity(PathSensitivity.NONE)
}

tasks.named("check") { dependsOn(testShop) }

tasks.jacocoTestReport {
    dependsOn(testShop)
    executionData(testShop.get())
}
