import dev.slne.surf.api.gradle.util.registerRequired
import dev.slne.surf.api.gradle.util.registerSoft
import dev.slne.surf.microservice.gradle.plugin.rabbit.RabbitModule

plugins {
    id("dev.slne.surf.api.gradle.paper-plugin")
    id("dev.slne.surf.microservice")
}

repositories {
    maven("https://repo.nexomc.com/releases")
}

surfMicroservice {
    withRabbitModule(RabbitModule.CLIENT_API)
}

surfPaperPluginApi {
    mainClass("dev.slne.surf.imp.paper.PaperMain")
    foliaSupported(true)

    serverDependencies {
        // The core client talks to the microservice through RabbitMQ
        registerRequired("surf-rabbitmq-paper")
        // Renders every player text in the player's language (plugin i18n API)
        registerRequired("surf-core-paper")
        // The imp NPC that opens the menu
        registerRequired("surf-npc-paper")
        // The gift package is a Nexo item
        registerRequired("Nexo")
        // Bans, for random recipients
        registerSoft("surf-punish-paper")
    }

    authors.addAll(listOf("Timonso"))
}

dependencies {
    api(projects.surfImpCore.surfImpCoreClient)
    compileOnly("dev.slne.surf.npc:surf-npc-api:1.6.11")
    compileOnly(libs.surf.core.api.paper)
    compileOnly("com.nexomc:nexo:1.30.2")
    compileOnly("dev.slne.surf.punish:surf-punish-api-common:1.4.0")

    testImplementation(libs.surf.core.i18n)
}

sourceSets.test {
    compileClasspath += sourceSets.main.get().compileClasspath
    runtimeClasspath += sourceSets.main.get().compileClasspath
}
