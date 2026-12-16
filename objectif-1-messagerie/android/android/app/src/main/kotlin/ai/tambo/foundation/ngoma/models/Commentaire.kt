package ai.tambo.foundation.ngoma.models

import ai.tambo.tmodeler.field.advanced.BoolField
import ai.tambo.tmodeler.field.advanced.ModelField
import ai.tambo.tmodeler.field.advanced.TimeField
import ai.tambo.tmodeler.field.common.TextField
import ai.tambo.tmodeler.model.TMignore
import ai.tambo.tmodeler.model.TModel
import ai.tambo.tmodeler.ms.Tms

class Commentaire : TModel<Commentaire>() {
    var publication = ModelField(Publication::class)
    var author = ModelField(User::class)
    var parent = ModelField(Commentaire::class)
    var content = TextField().default("")
    var createdAt = TimeField()
    var edited = BoolField().default(false)
    var deleted = BoolField().default(false)

    @TMignore var publication_ by publication
    @TMignore var author_ by author
    @TMignore var parent_ by parent
    @TMignore var content_ by content
    @TMignore var createdAt_ by createdAt
    @TMignore var edited_ by edited
    @TMignore var deleted_ by deleted

    companion object {
        val tms by lazy { Tms(Commentaire::class) }
    }
}
