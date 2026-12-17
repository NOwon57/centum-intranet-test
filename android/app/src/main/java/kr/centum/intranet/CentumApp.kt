package kr.centum.intranet

import android.app.Application
import kr.centum.intranet.push.ConsultReminders
import kr.centum.intranet.push.Notifications

class CentumApp : Application() {
    lateinit var graph: AppGraph
        private set

    override fun onCreate() {
        super.onCreate()
        graph = AppGraph(this)
        Notifications.createChannels(this)
        ConsultReminders.schedulePeriodic(this)
    }
}
