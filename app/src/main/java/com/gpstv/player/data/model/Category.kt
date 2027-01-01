package com.gpstv.player.data.model

data class Category(
    val id: String,
    val title: String,
    val count: Int
) {
    companion object {
        const val ID_ALL = "__ALL__"
    }
}
