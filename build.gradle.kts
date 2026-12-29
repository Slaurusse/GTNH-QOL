plugins {
    id("com.gtnewhorizons.gtnhconvention")
}

version = providers.gradleProperty("modVersion").get()

tasks.withType<Test>().configureEach {
    useJUnitPlatform()
}
