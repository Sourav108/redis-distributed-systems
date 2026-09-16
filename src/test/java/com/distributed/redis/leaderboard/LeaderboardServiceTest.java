package com.distributed.redis.leaderboard;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.DefaultTypedTuple;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ZSetOperations;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class LeaderboardServiceTest {

    @Mock
    private StringRedisTemplate stringRedisTemplate;

    @Mock
    private ZSetOperations<String, String> zSetOperations;

    private LeaderboardService leaderboardService;

    @BeforeEach
    void setUp() {
        when(stringRedisTemplate.opsForZSet()).thenReturn(zSetOperations);
        leaderboardService = new LeaderboardService(stringRedisTemplate);
    }

    @Test
    @DisplayName("Should upsert player score in Sorted Set")
    void testUpsertScore() {
        leaderboardService.upsertScore("leaderboard:weekly", "player_1", 250.0);
        verify(zSetOperations).add("leaderboard:weekly", "player_1", 250.0);
    }

    @Test
    @DisplayName("Should return 1-based rank for player")
    void testGetPlayerRank() {
        when(zSetOperations.reverseRank("leaderboard:weekly", "player_1")).thenReturn(0L);

        Long rank = leaderboardService.getPlayerRank("leaderboard:weekly", "player_1");

        assertEquals(1L, rank);
    }

    @Test
    @DisplayName("Should return Top K players sorted in descending order")
    void testGetTopPlayers() {
        Set<ZSetOperations.TypedTuple<String>> tuples = new LinkedHashSet<>();
        tuples.add(new DefaultTypedTuple<>("player_champ", 500.0));
        tuples.add(new DefaultTypedTuple<>("player_runner_up", 300.0));

        when(zSetOperations.reverseRangeWithScores("leaderboard:weekly", 0, 1)).thenReturn(tuples);

        List<LeaderboardService.LeaderboardEntry> top = leaderboardService.getTopPlayers("leaderboard:weekly", 2);

        assertEquals(2, top.size());
        assertEquals("player_champ", top.get(0).playerId());
        assertEquals(500.0, top.get(0).score());
        assertEquals(1L, top.get(0).rank());

        assertEquals("player_runner_up", top.get(1).playerId());
        assertEquals(300.0, top.get(1).score());
        assertEquals(2L, top.get(1).rank());
    }
}
