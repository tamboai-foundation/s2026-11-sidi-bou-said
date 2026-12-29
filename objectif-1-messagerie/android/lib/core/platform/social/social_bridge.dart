import 'package:flutter/foundation.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:ngoma/core/providers/user_provider.dart';
import 'social_models.dart';
import 'social_bridge_mock.dart';
import 'video_bridge_tmodeler.dart';
export 'social_models.dart';

abstract class UsersBridge implements Listenable {
  SocialUser get me;
  List<SocialUser> users([String query = '']);
  SocialUser? user(int id);
  void updateMyProfile({String? name, String? bio});
  Future<void> deleteAccount();
}

abstract class VideoBridge implements Listenable {
  List<VideoPost> feed();
  List<VideoPost> userPosts(int userId);
  VideoPost publish({required String caption, String? mediaPath});
  void editPost(int postId, String caption);
  void removePost(int postId);
  void toggleLike(int postId);
  List<PostComment> comments(int postId);
  void addComment(int postId, String text, {int? parentId});
  void editComment(int commentId, String text);
  void removeComment(int commentId);
  void toggleCommentLike(int commentId);
}

final usersBridgeProvider = Provider<UsersBridge>((ref) {
  ref.watch(userProvider.select((user) => user.id));
  return UsersBridgeMock(
    meName: () => ref.read(userProvider).fullName,
  );
});

final videoBridgeProvider = Provider<VideoBridge>(
  (ref) => VideoBridgeTModeler(),
);
