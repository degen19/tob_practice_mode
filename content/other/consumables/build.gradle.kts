plugins {
    id("base-conventions")
    id("game-cache-test-conventions")
}

dependencies {
    implementation(projects.api.attr)
    implementation(projects.api.pluginCommons)
    implementation(projects.api.specials)
    implementation(projects.api.spells)
    implementation(projects.api.spellsRunes)
    testImplementation(projects.api.invStorage)
    testImplementation(projects.api.registry)
}
