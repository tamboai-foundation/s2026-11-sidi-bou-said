import 'package:flutter/foundation.dart';
import 'package:flutter/services.dart';

import 'social_bridge.dart';

/// Pont natif des utilisateurs : TModeler (Kotlin) est la source de vérité.
/// Dart garde une copie pour répondre tout de suite aux écrans.
class UsersBridgeNative extends ChangeNotifier implements UsersBridge {
  UsersBridgeNative({required this.meName}) {
    refresh();
  }

  static const _channel = MethodChannel('com.ngoma/account');

  /// Nom de la session, utilisé tant que la copie n'est pas chargée.
  final String Function() meName;

  SocialUser? _me;
  List<SocialUser> _others = const [];
  bool _disposed = false;

  SocialUser _fromMap(Map<dynamic, dynamic> m) => SocialUser(
    id: (m['id'] as num).toInt(),
    name: m['name'] as String? ?? '',
    bio: m['bio'] as String? ?? '',
    joinedAt: m['joinedAt'] == null
        ? null
        : DateTime.fromMillisecondsSinceEpoch((m['joinedAt'] as num).toInt()),
  );

  /// Relit les utilisateurs dans la base (Kotlin).
  Future<void> refresh() async {
    try {
      final raw = await _channel.invokeMapMethod<String, dynamic>('loadUsers');
      if (raw == null || _disposed) return;
      _me = _fromMap(raw['me'] as Map);
      _others = [for (final item in raw['items'] as List) _fromMap(item as Map)];
      notifyListeners();
    } on PlatformException {
      // Pas de session (invité) : la liste reste vide.
    }
  }

  @override
  SocialUser get me =>
      _me ??
          SocialUser(
            id: 0,
            name: meName().trim().isEmpty ? 'Moi' : meName(),
          );

  @override
  List<SocialUser> users([String query = '']) {
    final q = query.trim().toLowerCase();
    return [me, ..._others]
        .where(
          (u) =>
      q.isEmpty ||
          u.name.toLowerCase().contains(q) ||
          u.bio.toLowerCase().contains(q),
    )
        .toList();
  }

  @override
  SocialUser? user(int id) {
    for (final u in [me, ..._others]) {
      if (u.id == id) return u;
    }
    return null;
  }

  @override
  void updateMyProfile({String? name, String? bio}) {
    final cleanName = name?.trim();
    final cleanBio = bio?.trim();
    // Affichage immédiat, puis enregistrement dans la base.
    _me = me.copyWith(
      name: (cleanName != null && cleanName.isNotEmpty) ? cleanName : null,
      bio: cleanBio,
    );
    notifyListeners();
    _channel
        .invokeMethod<void>('updateMyProfile', {'name': cleanName, 'bio': cleanBio})
        .then((_) => refresh())
        .catchError((Object _) => refresh());
  }

  @override
  Future<void> deleteAccount() => _channel.invokeMethod<void>('deleteAccount');

  @override
  void dispose() {
    _disposed = true;
    super.dispose();
  }
}