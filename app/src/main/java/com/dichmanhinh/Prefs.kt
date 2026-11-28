package com.dichmanhinh

import android.content.Context

object Prefs {
    private fun p(c: Context) = c.getSharedPreferences("cfg", Context.MODE_PRIVATE)
    /** 0 = Tự động (Trung/Nhật/Hàn/Anh), 1 = Tiếng Thái, 2 = Tất cả */
    fun mode(c: Context) = p(c).getInt("mode", 0)
    fun setMode(c: Context, v: Int) = p(c).edit().putInt("mode", v).apply()
    fun auto(c: Context) = p(c).getBoolean("auto", false)
    fun setAuto(c: Context, v: Boolean) = p(c).edit().putBoolean("auto", v).apply()
}
