package ai.tambo.foundation.ngoma.models

import ai.tambo.tmodeler.field.advanced.BoolField
import ai.tambo.tmodeler.field.advanced.TimeField
import ai.tambo.tmodeler.field.common.TextField
import ai.tambo.tmodeler.field.media.ImageField
import ai.tambo.tmodeler.field.secure.common.SecureTextField
import ai.tambo.tmodeler.model.TMignore
import ai.tambo.tmodeler.model.TModel
import ai.tambo.tmodeler.ms.Tms

class User : TModel<User>() {
    var fullName = TextField().default("")
    var email = TextField().default("")
    var phone = TextField().default("")
    var password = SecureTextField()
    var bio = TextField().default("")
    var avatar = ImageField()
    var isActive = BoolField().default(true)
    var joinedAt = TimeField()

    @TMignore var fullName_ by fullName
    @TMignore var email_ by email
    @TMignore var phone_ by phone
    @TMignore var password_ by password
    @TMignore var bio_ by bio
    @TMignore var avatar_ by avatar
    @TMignore var isActive_ by isActive
    @TMignore var joinedAt_ by joinedAt

    companion object {
        val tms by lazy { Tms(User::class) }
    }
}
