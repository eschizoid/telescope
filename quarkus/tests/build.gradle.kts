plugins {
    java
    jacoco
    id("io.quarkus") version "4.0.2.1"
}

description = "telescope-quarkus tests — Quarkus applications that exercise the extension's build steps and runtime"

// The Quarkus application plugin writes the application model QuarkusExtensionTest boots each test
// application from; an extension's own deployment module has none without the Quarkus extension
// plugin. Nothing here is published.

repositories {
    mavenCentral()
}

java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(25)
    }
}

dependencies {
    implementation(enforcedPlatform("io.quarkus.platform:quarkus-bom:4.0.2.1"))
    // The extension ahead of every other dependency, so the applications load the telescope projects
    // beside it rather than in the reloadable class loader of test mode.
    implementation(project(":quarkus"))
    implementation("io.quarkus:quarkus-arc")
    implementation("io.quarkus:quarkus-rest-jackson")
    implementation("io.quarkus:quarkus-hibernate-validator")
    // An edit mapper field that makes a reference to an entity binds the EntityManager the Hibernate
    // ORM extension provides.
    implementation("io.quarkus:quarkus-hibernate-orm")
    implementation("io.quarkus:quarkus-jdbc-h2")
    // The entity guide's Quarkus repository is a Panache one, and its service and resource take Lombok's
    // constructor.
    implementation("io.quarkus:quarkus-hibernate-orm-panache")
    testCompileOnly(libs.lombok)
    testAnnotationProcessor(libs.lombok)

    testImplementation(platform(libs.junitBom))
    testImplementation(libs.junitJupiter)
    testRuntimeOnly(libs.junitPlatformLauncher)
    testImplementation("io.quarkus:quarkus-junit-internal")
    testImplementation("io.quarkus:quarkus-arc-deployment")
    // Quarkus resolves the deployment artifact through its own application model, which the test
    // task does not track; naming it here makes a change to the build steps rerun the tests.
    testImplementation(project(":telescope-quarkus-deployment"))
    testImplementation("io.rest-assured:rest-assured")
    testImplementation("org.assertj:assertj-core:3.27.7")
    testAnnotationProcessor(project(":codegen"))
    // Mappers of modules of their own that carry no index, on the class path of every application.
    testImplementation(project(":telescope-quarkus-unindexed-stock"))
}

// The entity guide's Quarkus resource as the Quarkus consumer compiles it, which HeroResourceTest runs: the
// entities, requests and mapper fields both starters share, with the Quarkus repository, service and
// resource in place of the Spring ones.
sourceSets.test {
    val springConsumer = rootProject.file("spring-boot-starter/src/consumer/java")
    val springOnly = setOf("OrderController.java", "OrderService.java", "OrderRepository.java")
    java.srcDir(springConsumer)
    java.srcDir(rootProject.file("quarkus/src/consumer/java"))
    java.exclude { it.file.startsWith(springConsumer) && it.name in springOnly }
}

tasks.withType<JavaCompile>().configureEach {
    options.release = 21
    options.encoding = "UTF-8"
    options.compilerArgs.addAll(listOf("-Xlint:all,-processing,-serial", "-parameters"))
}

tasks.withType<Test>().configureEach {
    useJUnitPlatform()
    systemProperty("java.util.logging.manager", "org.jboss.logmanager.LogManager")
    // Any free port: the demo's tests take Quarkus's default test port, and a parallel build runs
    // both modules' tests at once.
    systemProperty("quarkus.http.test-port", "0")
}
