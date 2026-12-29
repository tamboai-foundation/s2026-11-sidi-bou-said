package ai.tambo.foundation.ngoma.services

import ai.tambo.foundation.ngoma.models.User
import ai.tambo.tmodeler.field.operation.eq
import ai.tambo.tmodeler.field.operation.like
import ai.tambo.tmodeler.ms.ext.*
import ai.tambo.tmodeler.scheduler.TmsScope
/** Résultat simple : une valeur, ou un code d'erreur lisible par Flutter. */
class Outcome<T>(val value: T? = null, val error: String? = null)

object UserService {

    context(_: TmsScope)
    fun findByEmail(email: String): User? {
        val t = User.tms.lambda
        return User.tms.with(t).lazy()
            .filter(t.email eq email.trim().lowercase())
            .build().firstOrNull()
    }

    context(_: TmsScope)
    fun findByPhone(phone: String): User? {
        if (phone.isBlank()) return null
        val t = User.tms.lambda
        return User.tms.with(t).lazy()
            .filter(t.phone eq phone.trim())
            .build().firstOrNull()
    }

    /** Create : email unique, mot de passe haché, session ouverte. */
    context(_: TmsScope)
    fun register(fullName: String, email: String, phone: String, password: String): Outcome<User> {
        if (fullName.isBlank() || email.isBlank() || password.length < 6)
            return Outcome(error = "INVALID_INPUT")
        if (findByEmail(email) != null) return Outcome(error = "EMAIL_ALREADY_USED")
        val u = User()
        u.fullName_ = fullName.trim()
        u.email_ = email.trim().lowercase()
        u.phone_ = phone.trim()
        u.password_ = PasswordHasher.hash(password)
        u.joinedAt_ = nowLocal()
        u.save()
        SessionService.open(u, rememberMe = true)
        return Outcome(u)
    }

    /** Read : connexion par email ou téléphone. */
    context(_: TmsScope)
    fun login(identifier: String, password: String, rememberMe: Boolean): Outcome<User> {
        val id = identifier.trim()
        val candidate = findByEmail(id) ?: findByPhone(id)
        val u = candidate?.takeIf { it.isActive_ && PasswordHasher.verify(password, it.password_) }            ?: return Outcome(error = "INVALID_CREDENTIALS")
        SessionService.open(u, rememberMe)
        return Outcome(u)
    }

    /** Read : liste et recherche sur nom ou bio (deux requêtes simples, fusionnées). */
    context(_: TmsScope)
    fun search(query: String): List<User> {
        val t = User.tms.lambda
        val q = "%${query.trim()}%"
        val byName = User.tms.with(t).lazy().filter(t.fullName like q).build().toList()
        val byBio = User.tms.with(t).lazy().filter(t.bio like q).build().toList()
        return (byName + byBio)
            .distinctBy { it._id_ }
            .filter { it.isActive_ }
            .sortedByDescending { it._id_ }
    }

    /** Update : seul le propriétaire modifie son profil (règle appliquée ici, pas dans l'UI). */
    context(_: TmsScope)
    fun updateProfile(targetId: Long, name: String?, bio: String?): Outcome<User> {
        val me = SessionService.current() ?: return Outcome(error = "NOT_LOGGED_IN")
        if (me._id_ != targetId) return Outcome(error = "FORBIDDEN")
        name?.takeIf { it.isNotBlank() }?.let { me.fullName_ = it.trim() }
        bio?.let { me.bio_ = it.trim() }
        me.update()
        return Outcome(me)
    }

    /** Delete : suppression logique, puis fermeture de la session. */
    context(_: TmsScope)
    fun deleteAccount(): Outcome<Boolean> {
        val me = SessionService.current() ?: return Outcome(error = "NOT_LOGGED_IN")
        me.isActive_ = false
        me.update()
        SessionService.close()
        return Outcome(true)
    }
}