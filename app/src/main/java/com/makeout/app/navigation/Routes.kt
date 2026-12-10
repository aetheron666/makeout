package com.makeout.app.navigation

object Routes {
    const val WELCOME = "welcome"
    const val AUTH = "auth"
    const val ONBOARDING = "onboarding"

    const val DISCOVER = "discover"
    const val LIKES = "likes"
    const val MATCHES = "matches"
    const val MESSAGES = "messages"
    const val PROFILE = "profile"

    const val SETTINGS = "settings"
    const val EDIT_PROFILE = "profile/edit"
    const val HEARTS = "hearts"
    const val SEARCH = "search"
    const val CHAT = "chat/{conversationId}"
    const val MATCH_CELEBRATION = "match/{matchId}/{otherUserId}"
    const val PROFILE_DETAIL = "profile/{userId}"
    const val LEGAL = "legal/{doc}"
    const val PRIVACY_SETTINGS = "privacy-settings"

    fun chat(conversationId: String) = "chat/$conversationId"
    fun match(matchId: String, otherUserId: String) = "match/$matchId/$otherUserId"
    fun profileDetail(userId: String) = "profile/$userId"
    fun legal(docKey: String) = "legal/$docKey"

    val primaryTabs = listOf(DISCOVER, LIKES, MATCHES, MESSAGES, PROFILE)

    fun isPrimary(route: String?): Boolean = route in primaryTabs
}
