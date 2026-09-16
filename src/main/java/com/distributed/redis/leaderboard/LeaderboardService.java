package com.distributed.redis.leaderboard;

import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ZSetOperations;
import org.springframework.stereotype.Service;

import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Module 3: Real-Time Leaderboard
 * Implements high-throughput ranking using Redis Sorted Sets (ZSET).
 * Under the hood: Skip List (O(log N) updates & range queries) + Hash Table (O(1) score lookup).
 */
@Service
public class LeaderboardService {

    private final StringRedisTemplate stringRedisTemplate;

    public LeaderboardService(StringRedisTemplate stringRedisTemplate) {
        this.stringRedisTemplate = stringRedisTemplate;
    }

    public void upsertScore(String leaderboardKey, String playerId, double score) {
        stringRedisTemplate.opsForZSet().add(leaderboardKey, playerId, score);
    }

    public Double incrementScore(String leaderboardKey, String playerId, double delta) {
        return stringRedisTemplate.opsForZSet().incrementScore(leaderboardKey, playerId, delta);
    }

    public Double getPlayerScore(String leaderboardKey, String playerId) {
        return stringRedisTemplate.opsForZSet().score(leaderboardKey, playerId);
    }

    /**
     * Gets 1-based rank (highest score = Rank 1)
     */
    public Long getPlayerRank(String leaderboardKey, String playerId) {
        Long zeroBasedRank = stringRedisTemplate.opsForZSet().reverseRank(leaderboardKey, playerId);
        return zeroBasedRank != null ? zeroBasedRank + 1 : null;
    }

    /**
     * Fetches Top K players with scores in descending order.
     */
    public List<LeaderboardEntry> getTopPlayers(String leaderboardKey, int k) {
        if (k <= 0) {
            return Collections.emptyList();
        }

        Set<ZSetOperations.TypedTuple<String>> tuples = 
                stringRedisTemplate.opsForZSet().reverseRangeWithScores(leaderboardKey, 0, k - 1);

        if (tuples == null || tuples.isEmpty()) {
            return Collections.emptyList();
        }

        long rankCounter = 1;
        List<LeaderboardEntry> entries = new java.util.ArrayList<>();
        for (ZSetOperations.TypedTuple<String> tuple : tuples) {
            entries.add(new LeaderboardEntry(
                    tuple.getValue(),
                    tuple.getScore() != null ? tuple.getScore() : 0.0,
                    rankCounter++
            ));
        }
        return entries;
    }

    public Long getTotalPlayers(String leaderboardKey) {
        return stringRedisTemplate.opsForZSet().zCard(leaderboardKey);
    }

    public record LeaderboardEntry(String playerId, double score, long rank) {}
}
