package com.remby.tv.ui.common

import android.content.Context
import com.remby.tv.App

object Strings {

    fun get(id: Int, vararg args: Any): String =
        if (args.isEmpty()) App.instance.getString(id) else App.instance.getString(id, *args)

    fun context(): Context = App.instance
}
