package ai.tambo.foundation.ngoma.models

import ai.tambo.tmodeler.field.advanced.BoolField
import ai.tambo.tmodeler.field.advanced.ModelField
import ai.tambo.tmodeler.field.advanced.TimeField
import ai.tambo.tmodeler.field.common.TextField
import ai.tambo.tmodeler.field.media.FileField
import ai.tambo.tmodeler.model.TMignore
import ai.tambo.tmodeler.model.TModel
import ai.tambo.tmodeler.ms.Tms

class Message : TModel<Message>() {
    var conversation = ModelField(Conversation::class)
    var sender = ModelField(User::class)
    var replyTo = ModelField(Message::class)
    var content = TextField().default("")
    var attachment = FileField()
    var sentAt = TimeField()
    var isRead = BoolField().default(false)
    var edited = BoolField().default(false)
    var deleted = BoolField().default(false)

    @TMignore var conversation_ by conversation
    @TMignore var sender_ by sender
    @TMignore var replyTo_ by replyTo
    @TMignore var content_ by content
    @TMignore var attachment_ by attachment
    @TMignore var sentAt_ by sentAt
    @TMignore var isRead_ by isRead
    @TMignore var edited_ by edited
    @TMignore var deleted_ by deleted

    companion object {
        val tms by lazy { Tms(Message::class) }
    }
}
