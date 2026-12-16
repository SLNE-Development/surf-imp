import dev.slne.surf.api.gradle.util.registerRequired
import dev.slne.surf.microservice.gradle.plugin.rabbit.RabbitModule

plugins {
    id("dev.slne.surf.api.gradle.paper-plugin")
    id("dev.slne.surf.microservice")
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
    }

    authors.addAll(listOf("Timonso"))
}

dependencies {
    api(projects.surfImpCore.surfImpCoreClient)
    compileOnly("dev.slne.surf.npc:surf-npc-api:1.6.11")
    compileOnly(libs.surf.core.api.paper)

    testImplementation(libs.surf.core.i18n)
}

sourceSets.test {
    compileClasspath += sourceSets.main.get().compileClasspath
    runtimeClasspath += sourceSets.main.get().compileClasspath
}
