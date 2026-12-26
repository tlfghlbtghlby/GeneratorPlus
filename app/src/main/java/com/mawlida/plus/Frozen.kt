package com.mawlida.plus

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.lang.reflect.Proxy

/** انتهاء الاشتراك: يبقى الحساب مسجّلاً للتصفح فقط، وتُمنع كل عمليات الكتابة من مكان واحد. */
object Frozen {
    var on by mutableStateOf(false)
    const val MSG = "انتهى الاشتراك، التطبيق للتصفح فقط. تواصل معنا للتجديد"
    private val WRITE = Regex("^(put|delete|drop|purge|restore|clear|assign|reset|wipe).*|.*(Pushed|Clean|Fail)$")
    private var lastToast = 0L

    /** يلفّ الـDAO: عند التجميد تتحول أي كتابة إلى لا شيء مع رسالة، أما القراءة فتعمل كالمعتاد. */
    fun wrap(ctx: Context, real: AppDao): AppDao {
        val app = ctx.applicationContext
        return Proxy.newProxyInstance(AppDao::class.java.classLoader, arrayOf(AppDao::class.java)) { _, m, args ->
            val isSuspend = args != null && args.isNotEmpty() && args.last() is kotlin.coroutines.Continuation<*>
            if (on && isSuspend && WRITE.matches(m.name)) {
                val now = System.currentTimeMillis()
                if (now - lastToast > 2500) { lastToast = now; Handler(Looper.getMainLooper()).post { Toast.makeText(app, MSG, Toast.LENGTH_SHORT).show() } }
                Unit
            } else try {
                if (args == null) m.invoke(real) else m.invoke(real, *args)
            } catch (e: java.lang.reflect.InvocationTargetException) { throw e.targetException }
        } as AppDao
    }
}
