package ai.tambo.foundation.ngoma.services

import ai.tambo.foundation.ngoma.models.Session
import ai.tambo.foundation.ngoma.models.User
import ai.tambo.tmodeler.ms.ext.*
import ai.tambo.tmodeler.scheduler.TmsScope

object SessionService {

    context(_: TmsScope)
    fun open(user: User, rememberMe: Boolean) {
        Session.tms.clear()
        val s = Session()
        s.currentUser_ = user
        s.rememberMe_ = rememberMe
        s.openedAt_ = nowLocal()
        s.save()
    }

    /** Utilisateur connecté, ou null. */
    context(_: TmsScope)
    fun current(): User? {
        val s = Session.tms.all().firstOrNull() ?: return null
        if (!s.rememberMe_ || !s.currentUser.available()) {
            Session.tms.clear()
            return null
        }
        val u = s.currentUser_
        if (!u.isActive_) {
            Session.tms.clear()
            return null
        }
        return u
    }

    context(_: TmsScope)
    fun close() {
        Session.tms.clear()
    }
}