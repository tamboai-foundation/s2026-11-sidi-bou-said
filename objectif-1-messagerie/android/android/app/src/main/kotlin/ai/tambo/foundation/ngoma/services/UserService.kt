package ai.tambo.foundation.ngoma.services
import ai.tambo.foundation.ngoma.models.User
import ai.tambo.tmodeler.field.operation.eq
import ai.tambo.tmodeler.field.operation.like
import ai.tambo.tmodeler.field.operation.or
import ai.tambo.tmodeler.field.operation.unaryMinus
import ai.tambo.tmodeler.ms.ext.*
import ai.tambo.tmodeler.scheduler.TmsScope
// À ajouter via l'IDE : TPassword, kotlinx.datetime (heure actuelle)

/** Résultat simple : soit une valeur, soit un code d'erreur lisible par Flutter. */
class Outcome<T>(val value: T? = null, val error: String? = null)

object UserService {

    context(TmsScope)
    fun findByEmail(email: String): User? {
        val t = User.tms.lambda
        return User.tms.with(t).lazy()
            .filter(t.email eq email.trim().lowercase())
            .build().firstOrNull()
    }

    /** Create : email unique, mot de passe haché. */
    context(TmsScope)
    fun register(fullName: String, email: String, phone: String, password: String): Outcome<User> {
        if (fullName.isBlank() || email.isBlank() || password.length < 6)
            return Outcome(error = "INVALID_INPUT")
        if (findByEmail(email) != null) return Outcome(error = "EMAIL_ALREADY_USED")
        val u = User()
        u.fullName_ = fullName.trim()
        u.email_ = email.trim().lowercase()
        u.phone_ = phone.trim()
        u.password_ = TPassword.hash(password)
        u.joinedAt_ = /* heure actuelle LocalDateTime */ Clock.System.now()
            .toLocalDateTime(TimeZone.currentSystemDefault())
        u.save()
        return Outcome(u)
    }

    /** Read : connexion par email ou téléphone. */
    context(TmsScope)
    fun login(identifier: String, password: String): Outcome<User> {
        val t = User.tms.lambda
        val id = identifier.trim()
        val u = User.tms.with(t).lazy()
            .filter((t.email eq id.lowercase()) or (t.phone eq id))
            .build()
            .firstOrNull { it.isActive_ && TPassword.verify(password, it.password_) }
        return if (u == null) Outcome(error = "INVALID_CREDENTIALS") else Outcome(u)
    }

    /** Read : liste et recherche sur nom ou bio. */
    context(TmsScope)
    fun search(query: String): List<User> {
        val t = User.tms.lambda
        val q = "%${query.trim()}%"
        return User.tms.with(t).lazy()
            .filter((t.fullName like q) or (t.bio like q))
            .order(-t._id)
            .build()
            .filter { it.isActive_ }
    }

    /** Update : règle métier, on ne modifie que son propre profil. */
    context(TmsScope)
    fun updateProfile(currentUserId: Long, targetId: Long, name: String?, bio: String?): Outcome<User> {
        if (currentUserId != targetId) return Outcome(error = "FORBIDDEN")
        val u = User.tms.get(targetId)
        name?.takeIf { it.isNotBlank() }?.let { u.fullName_ = it.trim() }
        bio?.let { u.bio_ = it.trim() }
        u.update()
        return Outcome(u)
    }

    /** Delete : désactivation (les messages et publications des autres modules restent valides). */
    context(TmsScope)
    fun deleteAccount(currentUserId: Long): Outcome<Boolean> {
        val u = User.tms.get(currentUserId)
        u.isActive_ = false
        u.update()
        return Outcome(true)
    }
}