package com.dokeraj.androtainer.models.retrofit

import com.google.gson.annotations.SerializedName

/**
 * GET /api/users/me
 *
 * API-key logins have no username to show, so the app used to fabricate one by
 * masking the key itself ("ptr..8g="), which is meaningless in the drawer. This
 * gets the real account name instead.
 */
data class PUserResponse(
    @SerializedName("Id") val id: Int = -1,
    @SerializedName("Username") val username: String? = null,
)
