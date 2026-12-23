import 'package:flutter/foundation.dart';
import 'package:flutter/services.dart';

import 'social_bridge.dart';
import 'social_bridge_mock.dart';

/// Implémentation de [VideoBridge] connectée aux modèles TModeler (Publication, Commentaire, Like).
class VideoBridgeTModeler extends ChangeNotifier implements VideoBridge {
  VideoBridgeTModeler({this.currentUserId = mockMeId}) {
    _loadFromTModeler();
  }

  static const MethodChannel _channel = MethodChannel('com.ngoma/social');
  final int currentUserId;

  int _tempId = -1;
  final List<VideoPost> _posts = [];
  final List<PostComment> _comments = [];

  Future<void> _loadFromTModeler() async {
    try {
      final raw = await _channel.invokeMapMethod<String, dynamic>('loadAll');
      if (raw == null) return;

      final rawPosts = (raw['posts'] as List<dynamic>? ?? []);
      final rawComments = (raw['comments'] as List<dynamic>? ?? []);

      _posts
        ..clear()
        ..addAll(rawPosts.map((e) => _parsePost(Map<String, dynamic>.from(e as Map))));

      _comments
        ..clear()
        ..addAll(rawComments.map((e) => _parseComment(Map<String, dynamic>.from(e as Map))));

      notifyListeners();
    } catch (_) {
      // Garde l'état local si le canal natif n'est pas encore prêt.
    }
  }

  VideoPost _parsePost(Map<String, dynamic> map) => VideoPost(
        id: (map['id'] as num).toInt(),
        authorId: (map['authorId'] as num?)?.toInt() ?? currentUserId,
        caption: map['caption'] as String? ?? '',
        mediaPath: map['mediaPath'] as String? ?? '',
        time: DateTime.fromMillisecondsSinceEpoch((map['time'] as num?)?.toInt() ?? DateTime.now().millisecondsSinceEpoch),
        edited: map['edited'] as bool? ?? false,
        likes: ((map['likes'] as List<dynamic>?) ?? []).map((e) => (e as num).toInt()).toSet(),
      );

  PostComment _parseComment(Map<String, dynamic> map) => PostComment(
        id: (map['id'] as num).toInt(),
        postId: (map['postId'] as num).toInt(),
        authorId: (map['authorId'] as num?)?.toInt() ?? currentUserId,
        text: map['text'] as String? ?? '',
        time: DateTime.fromMillisecondsSinceEpoch((map['time'] as num?)?.toInt() ?? DateTime.now().millisecondsSinceEpoch),
        parentId: (map['parentId'] as num?)?.toInt(),
        edited: map['edited'] as bool? ?? false,
        deleted: map['deleted'] as bool? ?? false,
        likes: ((map['likes'] as List<dynamic>?) ?? []).map((e) => (e as num).toInt()).toSet(),
      );

  @override
  List<VideoPost> feed() =>
      [..._posts]..sort((a, b) => b.time.compareTo(a.time));

  @override
  List<VideoPost> userPosts(int userId) =>
      feed().where((p) => p.authorId == userId).toList();

  @override
  VideoPost publish({required String caption, String? mediaPath}) {
    final tempId = _tempId--;
    final cleanCaption = caption.trim();
    final cleanPath = mediaPath ?? '';

    final optimistic = VideoPost(
      id: tempId,
      authorId: currentUserId,
      caption: cleanCaption,
      mediaPath: cleanPath,
      time: DateTime.now(),
    );
    _posts.add(optimistic);
    notifyListeners();

    _channel.invokeMapMethod<String, dynamic>('publish', {
      'authorId': currentUserId,
      'caption': cleanCaption,
      'mediaPath': cleanPath,
    }).then((saved) {
      if (saved != null) {
        final idx = _posts.indexWhere((p) => p.id == tempId);
        if (idx >= 0) {
          _posts[idx] = _parsePost(saved);
          notifyListeners();
        }
      }
    });

    return optimistic;
  }

  @override
  void editPost(int postId, String caption) {
    final clean = caption.trim();
    final idx = _posts.indexWhere((p) => p.id == postId);
    if (idx < 0) return;

    _posts[idx] = _posts[idx].copyWith(caption: clean, edited: true);
    notifyListeners();

    _channel.invokeMethod('editPost', {'postId': postId, 'caption': clean});
  }

  @override
  void removePost(int postId) {
    _posts.removeWhere((p) => p.id == postId);
    _comments.removeWhere((c) => c.postId == postId);
    notifyListeners();

    _channel.invokeMethod('removePost', {'postId': postId});
  }

  @override
  void toggleLike(int postId) {
    final idx = _posts.indexWhere((p) => p.id == postId);
    if (idx < 0) return;

    final likes = {..._posts[idx].likes};
    if (!likes.add(currentUserId)) likes.remove(currentUserId);
    _posts[idx] = _posts[idx].copyWith(likes: likes);
    notifyListeners();

    _channel.invokeMethod('toggleLike', {
      'postId': postId,
      'userId': currentUserId,
    });
  }

  @override
  List<PostComment> comments(int postId) =>
      _comments.where((c) => c.postId == postId).toList()
        ..sort((a, b) => a.time.compareTo(b.time));

  @override
  void addComment(int postId, String text, {int? parentId}) {
    final tempId = _tempId--;
    final clean = text.trim();

    _comments.add(
      PostComment(
        id: tempId,
        postId: postId,
        authorId: currentUserId,
        text: clean,
        time: DateTime.now(),
        parentId: parentId,
      ),
    );
    notifyListeners();

    _channel.invokeMapMethod<String, dynamic>('addComment', {
      'postId': postId,
      'authorId': currentUserId,
      'text': clean,
      'parentId': parentId,
    }).then((saved) {
      if (saved != null) {
        final idx = _comments.indexWhere((c) => c.id == tempId);
        if (idx >= 0) {
          _comments[idx] = _parseComment(saved);
          notifyListeners();
        }
      }
    });
  }

  @override
  void editComment(int commentId, String text) {
    final clean = text.trim();
    final idx = _comments.indexWhere((c) => c.id == commentId);
    if (idx < 0) return;

    _comments[idx] = _comments[idx].copyWith(text: clean, edited: true);
    notifyListeners();

    _channel.invokeMethod('editComment', {'commentId': commentId, 'text': clean});
  }

  @override
  void removeComment(int commentId) {
    final idx = _comments.indexWhere((c) => c.id == commentId);
    if (idx < 0) return;

    _comments[idx] = _comments[idx].copyWith(text: '', deleted: true);
    notifyListeners();

    _channel.invokeMethod('removeComment', {'commentId': commentId});
  }

  @override
  void toggleCommentLike(int commentId) {
    final idx = _comments.indexWhere((c) => c.id == commentId);
    if (idx < 0) return;

    final likes = {..._comments[idx].likes};
    if (!likes.add(currentUserId)) likes.remove(currentUserId);
    _comments[idx] = _comments[idx].copyWith(likes: likes);
    notifyListeners();

    _channel.invokeMethod('toggleCommentLike', {
      'commentId': commentId,
      'userId': currentUserId,
    });
  }
}
