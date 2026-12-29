plugins {
    java
}

group = "dev.pixelfire"

repositories {
    mavenCentral()
    maven("https://repo.papermc.io/repository/maven-public/")
}

val paperVersion: String by project

// A second plugin that drives real crafts on a real server. Never shipped. See docs/TESTING.md.
val selftest: SourceSet by sourceSets.creating {
    compileClasspath += sourceSets.main.get().output
}

dependencies {
    compileOnly("io.papermc.paper:paper-api:$paperVersion")
    "selftestCompileOnly"("io.papermc.paper:paper-api:$paperVersion")
    testImplementation("io.papermc.paper:paper-api:$paperVersion")
    testImplementation(platform("org.junit:junit-bom:5.13.4"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

java {
    toolchain.languageVersion = JavaLanguageVersion.of(25)
}

tasks.withType<JavaCompile>().configureEach {
    options.encoding = "UTF-8"
    options.compilerArgs.addAll(listOf("-Xlint:all,-processing,-serial,-classfile", "-parameters"))
}

tasks.processResources {
    val props = mapOf("version" to project.version)
    inputs.properties(props)
    filesMatching("plugin.yml") { expand(props) }
}

tasks.test {
    useJUnitPlatform()
}

val selftestJar by tasks.registering(Jar::class) {
    description = "Builds the server self-test plugin."
    archiveBaseName = "MovableSelfTest"
    from(selftest.output)
}

tasks.assemble {
    dependsOn(selftestJar)
}
