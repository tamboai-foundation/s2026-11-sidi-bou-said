package ai.tambo.foundation.ngoma.models

import ai.tambo.tmodeler.field.advanced.BoolField
import ai.tambo.tmodeler.field.advanced.ListField
import ai.tambo.tmodeler.field.advanced.TimeField
import ai.tambo.tmodeler.field.common.TextField
import ai.tambo.tmodeler.model.TMignore
import ai.tambo.tmodeler.model.TModel
import ai.tambo.tmodeler.ms.Tms

class Conversation : TModel<Conversation>() {
    var title = TextField().default("")
    var service = TextField().default("")
    var subjectType = TextField().default("")
    var subjectId = TextField().default("")
    var isGroup = BoolField().default(false)
    var participants = ListField(User::class)
    var updatedAt = TimeField()

    @TMignore var title_ by title
    @TMignore var service_ by service
    @TMignore var subjectType_ by subjectType
    @TMignore var subjectId_ by subjectId
    @TMignore var isGroup_ by isGroup
    @TMignore var participants_ by participants
    @TMignore var updatedAt_ by updatedAt

    companion object {
        val tms by lazy { Tms(Conversation::class) }
    }
}
