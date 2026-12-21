import 'dart:async';
import 'package:flutter/foundation.dart';
import 'package:flutter/services.dart';
import 'social_bridge.dart';

class VideoBridgeTModeler extends ChangeNotifier implements VideoBridge {
  VideoBridgeTModeler({required this.currentUserId}) {
    _sub = _events.receiveBroadcastStream().listen((event) {
      if (event is String) {
        if (event == 'posts') {
          unawaited(refreshFeed());
        } else if (event.startsWith('comments:')) {
          final postId = int.tryParse(event.split(':').last);
          if (postId != null) {
            unawaited(refreshComments(postId));
          }
        }
      }
    });
    unawaited(refreshFeed());
  }

  static const _channel = MethodChannel('com.ngoma/social_videos');
  static const _events = EventChannel('com.ngoma/social_videos/events');

  final int Function() currentUserId;
  StreamSubscription<dynamic>? _sub;

  List<VideoPost> _posts = const [];
  final Map<int, List<PostComment>> _comments = {};

  int get _uid => currentUserId();

  Future<void> refreshFeed() async {
    try {
      final raw = await _channel.invokeListMethod<dynamic>('getFeed', {
        'currentUserId': _uid,
      }) ??
          const [];
      _posts = [
        for (final item in raw)
          if (item is Map) _decodePost(Map<String, dynamic>.from(item)),
      ];
      for (final p in _posts) {
        await refreshComments(p.id, notify: false);
      }
      notifyListeners();
    } catch (e) {
      debugPrint('[VideoBridgeTModeler] refreshFeed error: $e');
    }
  }

  Future<void> refreshComments(int postId, {bool notify = true}) async {
    try {
      final raw = await _channel.invokeListMethod<dynamic>('getComments', {
        'currentUserId': _uid,
        'postId': postId,
      }) ??
          const [];
      _comments[postId] = [
        for (final item in raw)
          if (item is Map) _decodeComment(Map<String, dynamic>.from(item)),
      ];
      if (notify) notifyListeners();
    } catch (e) {
      debugPrint('[VideoBridgeTModeler] refreshComments error: $e');
    }
  }

  VideoPost _decodePost(Map<String, dynamic> map) => VideoPost(
    id: (map['id'] as num).toInt(),
    authorId: (map['authorId'] as num).toInt(),
    caption: map['caption'] as String? ?? '',
    mediaPath: map['mediaPath'] as String? ?? '',
    time: DateTime.fromMillisecondsSinceEpoch((map['time'] as num?)?.toInt() ?? 0),
    edited: map['edited'] as bool? ?? false,
    likes: {
      for (final id in (map['likes'] as List? ?? const []))
        if (id is num) id.toInt(),
    },
  );

  PostComment _decodeComment(Map<String, dynamic> map) => PostComment(
    id: (map['id'] as num).toInt(),
    postId: (map['postId'] as num).toInt(),
    authorId: (map['authorId'] as num).toInt(),
    text: map['text'] as String? ?? '',
    time: DateTime.fromMillisecondsSinceEpoch((map['time'] as num?)?.toInt() ?? 0),
    parentId: (map['parentId'] as num?)?.toInt(),
    edited: map['edited'] as bool? ?? false,
    deleted: map['deleted'] as bool? ?? false,
    likes: {
      for (final id in (map['likes'] as List? ?? const []))
        if (id is num) id.toInt(),
    },
  );

  int? _findPostIdOfComment(int commentId) {
    for (final entry in _comments.entries) {
      if (entry.value.any((c) => c.id == commentId)) return entry.key;
    }
    return null;
  }

  @override
  List<VideoPost> feed() => _posts;

  @override
  List<VideoPost> userPosts(int userId) =>
      _posts.where((p) => p.authorId == userId).toList();

  @override
  VideoPost publish({required String caption, String? mediaPath}) {
    final optimistic = VideoPost(
      id: DateTime.now().millisecondsSinceEpoch,
      authorId: _uid,
      caption: caption.trim(),
      mediaPath: mediaPath ?? '',
      time: DateTime.now(),
    );
    _posts = [optimistic, ..._posts];
    notifyListeners();

    unawaited(_channel.invokeMethod('publishPost', {
      'currentUserId': _uid,
      'caption': caption,
      'mediaPath': mediaPath ?? '',
    }));
    return optimistic;
  }

  @override
  void editPost(int postId, String caption) {
    unawaited(_channel.invokeMethod('editPost', {
      'currentUserId': _uid,
      'postId': postId,
      'caption': caption,
    }));
  }

  @override
  void removePost(int postId) {
    unawaited(_channel.invokeMethod('removePost', {
      'currentUserId': _uid,
      'postId': postId,
    }));
  }

  @override
  void toggleLike(int postId) {
    unawaited(_channel.invokeMethod('toggleLike', {
      'currentUserId': _uid,
      'postId': postId,
    }));
  }

  @override
  List<PostComment> comments(int postId) {
    if (!_comments.containsKey(postId)) {
      unawaited(refreshComments(postId));
    }
    return _comments[postId] ?? const [];
  }

  @override
  void addComment(int postId, String text, {int? parentId}) {
    final clean = text.trim();
    if (clean.isEmpty) return;

    // Affichage immédiat dans la liste
    final optimistic = PostComment(
      id: -DateTime.now().microsecondsSinceEpoch,
      postId: postId,
      authorId: _uid,
      text: clean,
      time: DateTime.now(),
      parentId: parentId,
    );
    _comments[postId] = [...(_comments[postId] ?? const []), optimistic];
    notifyListeners();

    unawaited(_channel.invokeMethod('addComment', {
      'currentUserId': _uid,
      'postId': postId,
      'text': clean,
      'parentId': parentId,
    }));
  }

  @override
  void editComment(int commentId, String text) {
    final clean = text.trim();
    if (clean.isEmpty) return;

    final postId = _findPostIdOfComment(commentId);
    if (postId != null) {
      _comments[postId] = [
        for (final c in _comments[postId]!)
          if (c.id == commentId && c.authorId == _uid)
            c.copyWith(text: clean, edited: true)
          else
            c,
      ];
      notifyListeners();
    }

    unawaited(_channel.invokeMethod('editComment', {
      'currentUserId': _uid,
      'commentId': commentId,
      'text': clean,
    }));
  }

  @override
  void removeComment(int commentId) {
    final postId = _findPostIdOfComment(commentId);
    if (postId != null) {
      final list = _comments[postId]!;
      final hasReplies = list.any((c) => c.parentId == commentId && !c.deleted);
      _comments[postId] = [
        for (final c in list)
          if (c.id == commentId && c.authorId == _uid)
            if (hasReplies) c.copyWith(text: '', deleted: true) else ...[]
          else
            c,
      ];
      notifyListeners();
    }

    unawaited(_channel.invokeMethod('removeComment', {
      'currentUserId': _uid,
      'commentId': commentId,
    }));
  }

  @override
  void toggleCommentLike(int commentId) {
    final postId = _findPostIdOfComment(commentId);
    if (postId != null) {
      _comments[postId] = [
        for (final c in _comments[postId]!)
          if (c.id == commentId)
            c.copyWith(
              likes: c.likes.contains(_uid)
                  ? ({...c.likes}..remove(_uid))
                  : {...c.likes, _uid},
            )
          else
            c,
      ];
      notifyListeners();
    }

    unawaited(_channel.invokeMethod('toggleCommentLike', {
      'currentUserId': _uid,
      'commentId': commentId,
    }));
  }

  @override
  void dispose() {
    _sub?.cancel();
    super.dispose();
  }
}
