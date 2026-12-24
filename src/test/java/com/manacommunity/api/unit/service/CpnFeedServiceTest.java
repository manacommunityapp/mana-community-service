package com.manacommunity.api.unit.service;

import com.manacommunity.api.cpn.entity.CpnPost;
import com.manacommunity.api.cpn.repository.CpnMemberProfileRepository;
import com.manacommunity.api.cpn.repository.CpnPostLikeRepository;
import com.manacommunity.api.cpn.repository.CpnPostRepository;
import com.manacommunity.api.cpn.service.CpnFeedService;
import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.user.model.AppUser;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@DisplayName("CPN feed")
class CpnFeedServiceTest {

    private final CpnPostRepository posts = mock(CpnPostRepository.class);
    private final CpnPostLikeRepository likes = mock(CpnPostLikeRepository.class);
    private final CpnMemberProfileRepository profiles = mock(CpnMemberProfileRepository.class);
    private final CpnFeedService service = new CpnFeedService(posts, likes, profiles);

    private static AppUser user(long id) {
        return AppUser.builder().id(id).fullName("User " + id).flatNo("A-10" + id).community(Community.builder().id(1L).build()).build();
    }

    @Test
    @DisplayName("Posts are cleaned, liked once per person, and only the author removes them; other societies see nothing")
    void flow() {
        when(profiles.findByUserId(anyLong())).thenReturn(Optional.empty());
        when(posts.save(any())).thenAnswer(i -> { CpnPost p = i.getArgument(0); if (p.getId() == null) p.setId(5L); return p; });
        var view = service.create(user(1), 1L, new CpnFeedService.CreateRequest("hiring", "  We are hiring a designer  ", List.of("#Design!", "design", " ")));
        assertThat(view.type()).isEqualTo("HIRING");
        assertThat(view.content()).isEqualTo("We are hiring a designer");
        assertThat(view.hashtags()).containsExactly("Design", "design");
        assertThat(view.authorTower()).isEqualTo("A");
        assertThat(view.mine()).isTrue();
        assertThatThrownBy(() -> service.create(user(1), 1L, new CpnFeedService.CreateRequest(null, " ", null))).isInstanceOf(IllegalArgumentException.class);

        CpnPost saved = CpnPost.builder().id(5L).communityId(1L).authorUserId(1L).authorName("User 1").postType("HIRING").content("x").build();
        when(posts.findById(5L)).thenReturn(Optional.of(saved));
        when(likes.existsByPostIdAndUserId(5L, 2L)).thenReturn(false, true);
        assertThat(service.toggleLike(user(2), 1L, 5L)).isTrue();
        assertThat(service.toggleLike(user(2), 1L, 5L)).isFalse();
        verify(likes).deleteByPostIdAndUserId(5L, 2L);

        assertThatThrownBy(() -> service.toggleLike(user(3), 2L, 5L)).isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> service.delete(user(2), 1L, 5L)).isInstanceOf(AccessDeniedException.class);
        service.delete(user(1), 1L, 5L);
        assertThat(saved.isDeleted()).isTrue();
    }

    @Test
    @DisplayName("The feed shows like counts and whether I liked each post")
    void feed() {
        CpnPost a = CpnPost.builder().id(1L).communityId(1L).authorUserId(9L).authorName("A").postType("GENERAL").content("hi").hashtags("").build();
        when(posts.findTop100ByCommunityIdAndDeletedFalseOrderByCreatedAtDesc(1L)).thenReturn(List.of(a));
        when(likes.countsFor(any())).thenReturn(List.<Object[]>of(new Object[]{1L, 3L}));
        when(likes.likedBy(eq(2L), any())).thenReturn(List.of(1L));
        var feed = service.feed(user(2), 1L);
        assertThat(feed.get(0).reactionsCount()).isEqualTo(3);
        assertThat(feed.get(0).hasUserLiked()).isTrue();
        assertThat(feed.get(0).mine()).isFalse();
    }
}
