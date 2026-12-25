pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        // rustls-platform-verifier's Android part, copied from the maven-archive branch of its repository
        maven(url = uri("app/maven")) { content { includeGroup("org.rustls") } }
    }
}
rootProject.name = "torrento-drive"
include(":app")
