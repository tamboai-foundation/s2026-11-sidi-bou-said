package ai.tambo.foundation.ngoma.models

import ai.tambo.tmodeler.field.advanced.BoolField
import ai.tambo.tmodeler.field.advanced.ModelField
import ai.tambo.tmodeler.field.advanced.TimeField
import ai.tambo.tmodeler.field.common.IntField
import ai.tambo.tmodeler.field.common.TextField
import ai.tambo.tmodeler.field.media.FileField
import ai.tambo.tmodeler.model.TMignore
import ai.tambo.tmodeler.model.TModel
import ai.tambo.tmodeler.ms.Tms

class Message : TModel<Message>() {

    var content = TextField().default("")
    var conversation = ModelField(Conversation::class)
    var sender = ModelField(User::class)
    var replyTo = ModelField(Message::class).nullable()
    var type = TextField().default("text")
    var media = FileField().nullable()
    var mediaType = TextField().default("")
    var mediaPath = TextField().default("")
    var mediaLabel = TextField().default("")
    var clientMessageId = IntField().default(0)
    var isEdited = BoolField().default(false)
    var isDeleted = BoolField().default(false)
    var isRead = BoolField().default(false)
    var isForwarded = BoolField().default(false)
    var delivery = TextField().default("sent")
    var createdAt = TimeField()
    var updatedAt = TimeField()

    @TMignore var content_ by content
    @TMignore var conversation_ by conversation
    @TMignore var sender_ by sender
    @TMignore var replyTo_ by replyTo
    @TMignore var type_ by type
    @TMignore var media_ by media
    @TMignore var mediaType_ by mediaType
    @TMignore var mediaPath_ by mediaPath
    @TMignore var mediaLabel_ by mediaLabel
    @TMignore var clientMessageId_ by clientMessageId
    @TMignore var isEdited_ by isEdited
    @TMignore var isDeleted_ by isDeleted
    @TMignore var isRead_ by isRead
    @TMignore var isForwarded_ by isForwarded
    @TMignore var delivery_ by delivery
    @TMignore var createdAt_ by createdAt
    @TMignore var updatedAt_ by updatedAt

    companion object {
        val tms by lazy { Tms(Message::class) }
    }
}
