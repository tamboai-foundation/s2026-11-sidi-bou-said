import 'dart:convert';
import 'package:flutter/foundation.dart';
import 'package:flutter/services.dart';
import 'package:shared_preferences/shared_preferences.dart';

import 'social_bridge.dart';
import 'social_bridge_mock.dart';

/// Implémentation de [VideoBridge] connectée aux modèles TModeler (Publication, Commentaire, Like).
class VideoBridgeTModeler extends ChangeNotifier implements VideoBridge {
  VideoBridgeTModeler({this.currentUserId = mockMeId}) {
    _init();
  }

  static const MethodChannel _channel = MethodChannel('com.ngoma/social');
  static const String _cacheKey = 'ngoma_social_publications_v1';
  final int currentUserId;

  int _tempId = 1;
  final List<VideoPost> _posts = [];
  final List<PostComment> _comments = [];

  Future<void> _init() async {
    await _restoreLocalCache();
    await _loadFromTModeler();
  }

  Future<void> _restoreLocalCache() async {
    try {
      final prefs = await SharedPreferences.getInstance();
      final rawJson = prefs.getString(_cacheKey);
      if (rawJson == null || rawJson.isEmpty) return;
      final data = jsonDecode(rawJson) as Map<String, dynamic>;
      final rawPosts = (data['posts'] as List<dynamic>? ?? []);
      final rawComments = (data['comments'] as List<dynamic>? ?? []);
      _posts
        ..clear()
        ..addAll(rawPosts.map((e) => _parsePost(Map<String, dynamic>.from(e as Map))));
      _comments
        ..clear()
        ..addAll(rawComments.map((e) => _parseComment(Map<String, dynamic>.from(e as Map))));
      for (final p in _posts) {
        if (p.id >= _tempId) _tempId = p.id + 1;
      }
      for (final c in _comments) {
        if (c.id >= _tempId) _tempId = c.id + 1;
      }
      notifyListeners();
    } catch (_) {}
  }

  Future<void> _saveLocalCache() async {
    try {
      final prefs = await SharedPreferences.getInstance();
      final payload = jsonEncode({
        'posts': _posts.map((p) => {
              'id': p.id,
              'authorId': p.authorId,
              'caption': p.caption,
              'mediaPath': p.mediaPath,
              'time': p.time.millisecondsSinceEpoch,
              'edited': p.edited,
              'likes': p.likes.toList(),
            }).toList(),
        'comments': _comments.map((c) => {
              'id': c.id,
              'postId': c.postId,
              'authorId': c.authorId,
              'text': c.text,
              'time': c.time.millisecondsSinceEpoch,
              'parentId': c.parentId,
              'edited': c.edited,
              'deleted': c.deleted,
              'likes': c.likes.toList(),
            }).toList(),
      });
      await prefs.setString(_cacheKey, payload);
    } catch (_) {}
  }

  Future<void> _loadFromTModeler() async {
    try {
      final raw = await _channel.invokeMapMethod<String, dynamic>('loadAll');
      if (raw == null) return;
      final rawPosts = (raw['posts'] as List<dynamic>? ?? []);
      final rawComments = (raw['comments'] as List<dynamic>? ?? []);
      if (rawPosts.isNotEmpty || rawComments.isNotEmpty) {
        _posts
          ..clear()
          ..addAll(rawPosts.map((e) => _parsePost(Map<String, dynamic>.from(e as Map))));
        _comments
          ..clear()
          ..addAll(rawComments.map((e) => _parseComment(Map<String, dynamic>.from(e as Map))));
        await _saveLocalCache();
        notifyListeners();
      }
    } catch (_) {}
  }

  VideoPost _parsePost(Map<String, dynamic> map) => VideoPost(
        id: (map['id'] as num).toInt(),
        authorId: (map['authorId'] as num?)?.toInt() ?? currentUserId,
        caption: map['caption'] as String? ?? '',
        mediaPath: map['mediaPath'] as String? ?? '',
        time: DateTime.fromMillisecondsSinceEpoch(
            (map['time'] as num?)?.toInt() ?? DateTime.now().millisecondsSinceEpoch),
        edited: map['edited'] as bool? ?? false,
        likes: ((map['likes'] as List<dynamic>?) ?? []).map((e) => (e as num).toInt()).toSet(),
      );

  PostComment _parseComment(Map<String, dynamic> map) => PostComment(
        id: (map['id'] as num).toInt(),
        postId: (map['postId'] as num).toInt(),
        authorId: (map['authorId'] as num?)?.toInt() ?? currentUserId,
        text: map['text'] as String? ?? '',
        time: DateTime.fromMillisecondsSinceEpoch(
            (map['time'] as num?)?.toInt() ?? DateTime.now().millisecondsSinceEpoch),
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
    final id = _tempId++;
    final cleanCaption = caption.trim();
    final cleanPath = mediaPath ?? '';

    final post = VideoPost(
      id: id,
      authorId: currentUserId,
      caption: cleanCaption,
      mediaPath: cleanPath,
      time: DateTime.now(),
    );
    _posts.add(post);
    _saveLocalCache();
    notifyListeners();

    _channel.invokeMapMethod<String, dynamic>('publish', {
      'authorId': currentUserId,
      'caption': cleanCaption,
      'mediaPath': cleanPath,
    }).then((saved) {
      if (saved != null) {
        final idx = _posts.indexWhere((p) => p.id == id);
        if (idx >= 0) {
          _posts[idx] = _parsePost(saved);
          _saveLocalCache();
          notifyListeners();
        }
      }
    }).catchError((_) {});

    return post;
  }

  @override
  void editPost(int postId, String caption) {
    final clean = caption.trim();
    final idx = _posts.indexWhere((p) => p.id == postId);
    if (idx < 0) return;

    _posts[idx] = _posts[idx].copyWith(caption: clean, edited: true);
    _saveLocalCache();
    notifyListeners();

    _channel.invokeMethod('editPost', {'postId': postId, 'caption': clean}).catchError((_) {});
  }

  @override
  void removePost(int postId) {
    _posts.removeWhere((p) => p.id == postId);
    _comments.removeWhere((c) => c.postId == postId);
    _saveLocalCache();
    notifyListeners();

    _channel.invokeMethod('removePost', {'postId': postId}).catchError((_) {});
  }

  @override
  void toggleLike(int postId) {
    final idx = _posts.indexWhere((p) => p.id == postId);
    if (idx < 0) return;

    final likes = {..._posts[idx].likes};
    if (!likes.add(currentUserId)) likes.remove(currentUserId);
    _posts[idx] = _posts[idx].copyWith(likes: likes);
    _saveLocalCache();
    notifyListeners();

    _channel.invokeMethod('toggleLike', {
      'postId': postId,
      'userId': currentUserId,
    }).catchError((_) {});
  }

  @override
  List<PostComment> comments(int postId) =>
      _comments.where((c) => c.postId == postId).toList()
        ..sort((a, b) => a.time.compareTo(b.time));

  @override
  void addComment(int postId, String text, {int? parentId}) {
    final id = _tempId++;
    final clean = text.trim();

    _comments.add(
      PostComment(
        id: id,
        postId: postId,
        authorId: currentUserId,
        text: clean,
        time: DateTime.now(),
        parentId: parentId,
      ),
    );
    _saveLocalCache();
    notifyListeners();

    _channel.invokeMapMethod<String, dynamic>('addComment', {
      'postId': postId,
      'authorId': currentUserId,
      'text': clean,
      'parentId': parentId,
    }).then((saved) {
      if (saved != null) {
        final idx = _comments.indexWhere((c) => c.id == id);
        if (idx >= 0) {
          _comments[idx] = _parseComment(saved);
          _saveLocalCache();
          notifyListeners();
        }
      }
    }).catchError((_) {});
  }

  @override
  void editComment(int commentId, String text) {
    final clean = text.trim();
    final idx = _comments.indexWhere((c) => c.id == commentId);
    if (idx < 0) return;

    _comments[idx] = _comments[idx].copyWith(text: clean, edited: true);
    _saveLocalCache();
    notifyListeners();

    _channel.invokeMethod('editComment', {'commentId': commentId, 'text': clean}).catchError((_) {});
  }

  @override
  void removeComment(int commentId) {
    final idx = _comments.indexWhere((c) => c.id == commentId);
    if (idx < 0) return;

    _comments[idx] = _comments[idx].copyWith(text: '', deleted: true);
    _saveLocalCache();
    notifyListeners();

    _channel.invokeMethod('removeComment', {'commentId': commentId}).catchError((_) {});
  }

  @override
  void toggleCommentLike(int commentId) {
    final idx = _comments.indexWhere((c) => c.id == commentId);
    if (idx < 0) return;

    final likes = {..._comments[idx].likes};
    if (!likes.add(currentUserId)) likes.remove(currentUserId);
    _comments[idx] = _comments[idx].copyWith(likes: likes);
    _saveLocalCache();
    notifyListeners();

    _channel.invokeMethod('toggleCommentLike', {
      'commentId': commentId,
      'userId': currentUserId,
    }).catchError((_) {});
  }
}
