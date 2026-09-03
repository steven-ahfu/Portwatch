package com.ahfu.portwatch.models

import android.os.Parcelable
import kotlinx.parcelize.Parcelize

@Parcelize
data class Kontainers(
    val containers: List<Kontainer>,
) : Parcelable
