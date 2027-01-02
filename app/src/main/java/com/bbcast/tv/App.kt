package com.bbcast.tv

import android.annotation.SuppressLint
import android.app.Activity
import android.app.Application
import android.content.Context
import android.os.Bundle

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        ctx = this
        registerActivityLifecycleCallbacks(object : ActivityLifecycleCallbacks {
            override fun onActivityResumed(activity: Activity) {
                if (activity !is InstallBridgeActivity) topActivity = activity
            }
            override fun onActivityPaused(activity: Activity) {
                if (topActivity === activity) {
                    topActivity = null
                    BbAccessibilityService.dismissActivityPrompt()
                }
            }
            override fun onActivityDestroyed(activity: Activity) {
                if (topActivity === activity) {
                    topActivity = null
                    BbAccessibilityService.dismissActivityPrompt()
                }
            }
            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {}
            override fun onActivityStarted(activity: Activity) {}
            override fun onActivityStopped(activity: Activity) {}
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}
        })
        Diag.init(this)
        Auth.init(this)
        Pushes.init(this)
        Remote.init(this)
    }

    companion object {
        /** 按电视系统语言生成文字（日志、没有界面的代码）；系统语言变了它的资源也跟着变 */
        @SuppressLint("StaticFieldLeak")
        lateinit var ctx: Context
            private set

        /** 当前处在前台的 BB Cast 界面：无障碍不可用时供接收与授权确认框在前台界面内回退弹出 */
        @SuppressLint("StaticFieldLeak")
        @Volatile var topActivity: Activity? = null
            private set
    }
}
