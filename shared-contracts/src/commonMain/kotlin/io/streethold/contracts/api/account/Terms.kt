package io.streethold.contracts.api.account

import kotlinx.serialization.Serializable

/** The terms of use and the privacy policy the app goes by. */
object Terms {
    const val VERSION = 6

    /** The last with a change that matters: whoever agreed to an older one is asked again. A small change only makes [VERSION] higher. */
    const val ASKS = 6

    /** The first that says followers see the map of a run. */
    const val MAP = 5

    /** Pages of the server, open to anyone. */
    const val TERMS = "/legal/terms"
    const val PRIVACY = "/legal/privacy"
    const val RULES = "/legal/rules"
    const val DELETE_ACCOUNT = "/legal/delete-account"
}

/** `PUT /me/terms`: you agree to them, and to the app using the health data you give it. */
@Serializable
data class AgreeRequest(val version: Int)
