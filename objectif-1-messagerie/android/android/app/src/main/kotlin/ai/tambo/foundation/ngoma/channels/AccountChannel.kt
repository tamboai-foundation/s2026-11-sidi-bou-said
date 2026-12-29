package ai.tambo.foundation.ngoma.channels

import ai.tambo.foundation.ngoma.models.User
import ai.tambo.foundation.ngoma.services.Outcome
import ai.tambo.foundation.ngoma.services.SessionService
import ai.tambo.foundation.ngoma.services.UserService
import ai.tambo.tmodeler.scheduler.TGate
import ai.tambo.tmodeler.scheduler.TmsScope
import io.flutter.embedding.engine.FlutterEngine
import io.flutter.plugin.common.EventChannel
import io.flutter.plugin.common.MethodCall
import io.flutter.plugin.common.MethodChannel
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant

/**
 * Pont Flutter <-> services du module Utilisateurs.
 * Les règles métier restent dans UserService / SessionService : ici on ne fait que
 * traduire les messages de Flutter et mettre les réponses au format attendu.
 */
object AccountChannel {
    private const val CHANNEL = "com.ngoma/account"
    private const val EVENTS = "com.ngoma/account/events"

    /** Erreur avec un code stable, lisible côté Dart (PlatformException.code). */
    class Failure(val code: String, message: String) : Exception(message)
    private class UnsupportedMethod : Exception()

    private var sink: EventChannel.EventSink? = null

    private val actions = listOf("explore", "message", "save", "pay", "manageAccount", "manageService")

    fun register(engine: FlutterEngine) {
        val messenger = engine.dartExecutor.binaryMessenger

        EventChannel(messenger, EVENTS).setStreamHandler(object : EventChannel.StreamHandler {
            override fun onListen(args: Any?, events: EventChannel.EventSink?) { sink = events }
            override fun onCancel(args: Any?) { sink = null }
        })

        MethodChannel(messenger, CHANNEL).setMethodCallHandler { call, result ->
            // Toute opération sur les données passe par TGate.data (règle de TModeler).
            TGate.data {
                val outcome = runCatching { dispatch(call) }
                // La réponse à Flutter doit partir du thread principal, une seule fois.
                TGate.main { reply(result, outcome) }
            }
        }
    }

    /** Dit à Flutter « la session a changé, relis-la » (le signal ne contient aucune donnée). */
    private fun notifySessionChanged() = TGate.main { sink?.success("session") }

    private fun reply(result: MethodChannel.Result, outcome: Result<Any?>) {
        outcome
            .onSuccess { result.success(it) }
            .onFailure { e ->
                when (e) {
                    is Failure -> result.error(e.code, e.message, null)
                    is UnsupportedMethod -> result.notImplemented()
                    else -> result.error("ACCOUNT_ERROR", e.message, null)
                }
            }
    }

    private fun <T> Outcome<T>.orFail(): T =
        value ?: throw Failure(error ?: "UNKNOWN", error ?: "Opération impossible")

    private fun MethodCall.str(key: String): String = argument<String>(key) ?: ""

    // ---------- Formats de réponse attendus par Flutter ----------

    private fun userMillis(u: User): Long? = runCatching {
        u.joinedAt_.toInstant(TimeZone.currentSystemDefault()).toEpochMilliseconds()
    }.getOrNull()

    /** Utilisateur pour l'écran Personnes (SocialUser). */
    private fun userDto(u: User): Map<String, Any?> = mapOf(
        "id" to u._id_,
        "name" to u.fullName_,
        "bio" to u.bio_,
        "joinedAt" to userMillis(u),
    )

    /** Utilisateur pour la session (UserProfile.fromJson). `id` doit être un entier > 0. */
    private fun sessionUser(u: User): Map<String, Any?> {
        val parts = u.fullName_.trim().split(" ", limit = 2)
        return mapOf(
            "id" to u._id_,
            "firstName" to parts[0],
            "lastName" to parts.getOrElse(1) { "" },
            "email" to u.email_,
            "phone" to u.phone_,
            "kycStatus" to "verified",
            "preferredLanguage" to "fr",
            "activeServices" to listOf("hub", "activity"),
        )
    }

    context(_: TmsScope)
    private fun sessionMap(): Map<String, Any?> {
        val user = SessionService.current()
        val authenticated = user != null
        return mapOf(
            "status" to if (authenticated) "authenticated" else "guest",
            "user" to user?.let { sessionUser(it) },
            "destination" to if (authenticated) "/hub" else "/auth",
            "access" to actions.map { action ->
                val allowed = action == "explore" || authenticated
                mapOf(
                    "action" to action,
                    "allowed" to allowed,
                    "blocker" to if (allowed) "none" else "authentication",
                    "resolutionRoute" to if (allowed) null else "/auth",
                )
            },
        )
    }

    context(_: TmsScope)
    private fun requireMe(): User =
        SessionService.current() ?: throw Failure("NOT_LOGGED_IN", "Vous n'êtes pas connecté.")

    // ---------- Les messages reçus de Flutter ----------

    context(_: TmsScope)
    private fun dispatch(call: MethodCall): Any? = when (call.method) {
        // Session
        "restoreSession", "getSessionSnapshot" -> sessionMap()

        "register" -> {
            UserService.register(
                call.str("fullName"), call.str("email"), call.str("phone"), call.str("password"),
            ).orFail()                       // le code SMS/e-mail (`code`) n'est pas vérifié ici
            sessionMap()
        }

        "login" -> {
            UserService.login(
                call.str("identifier"), call.str("password"),
                call.argument<Boolean>("rememberMe") ?: true,
            ).orFail()
            sessionMap()
        }

        "logout" -> { SessionService.close(); sessionMap() }

        "requestOtp" -> null                 // pas de service d'e-mail dans ce projet

        "socialLogin" -> throw Failure("UNSUPPORTED", "Connexion sociale indisponible.")

        "updateProfile" -> {
            val me = requireMe()
            val fields = call.argument<Map<String, Any?>>("fields") ?: emptyMap()
            val first = (fields["firstName"] as? String)?.trim()
            val last = (fields["lastName"] as? String)?.trim()
            val name = if (first == null && last == null) null else "${first ?: ""} ${last ?: ""}".trim()
            UserService.updateProfile(me._id_, name, null).orFail()
            sessionMap()
        }

        // Écrans « services » du modèle de départ : rien à enregistrer, on renvoie la session.
        "activateService", "setServiceRole", "deactivateService",
        "updateServiceData", "submitKyc" -> sessionMap()

        "getProfessionalSpaces" -> emptyList<Any>()

        // Écran Personnes et Profil
        "loadUsers" -> {
            val me = requireMe()
            mapOf(
                "me" to userDto(me),
                "items" to UserService.search("")
                    .filter { it._id_ != me._id_ }
                    .map { userDto(it) },
            )
        }

        "updateMyProfile" -> {
            val me = requireMe()
            val updated = UserService.updateProfile(
                me._id_, call.argument<String>("name"), call.argument<String>("bio"),
            ).orFail()
            notifySessionChanged()
            userDto(updated)
        }

        "deleteAccount" -> {
            UserService.deleteAccount().orFail()
            notifySessionChanged()
            null
        }

        else -> throw UnsupportedMethod()
    }
}