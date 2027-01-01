package com.tomatolive.location.infrastructure;

import com.tomatolive.common.geo.GeoPoint;
import com.tomatolive.location.application.LocationProperties;
import com.tomatolive.location.application.LocationStore;
import com.tomatolive.location.application.NearbyRider;
import com.tomatolive.location.application.RiderPosition;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.geo.Distance;
import org.springframework.data.geo.GeoResult;
import org.springframework.data.geo.GeoResults;
import org.springframework.data.geo.Metrics;
import org.springframework.data.geo.Point;
import org.springframework.data.redis.connection.RedisGeoCommands;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.domain.geo.GeoReference;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * rider:geo  - GEO set, member = rider id, position = (LONGITUDE, latitude)
 * rider:seen - ZSET, member = rider id, score = epoch millis of the last ping
 */
@Component
public class RedisLocationStore implements LocationStore {

    static final String GEO_KEY = "rider:geo";
    static final String SEEN_KEY = "rider:seen";
    private static final Logger log = LoggerFactory.getLogger(RedisLocationStore.class);

    private final StringRedisTemplate redis;
    private final LocationProperties props;
    private final Clock clock;

    public RedisLocationStore(StringRedisTemplate redis, LocationProperties props, Clock clock) {
        this.redis = redis;
        this.props = props;
        this.clock = clock;
    }

    @Override
    public void save(UUID riderId, GeoPoint point, Instant at) {
        String member = riderId.toString();
        // Redis GEO takes LONGITUDE first: Point(x = lng, y = lat)
        redis.opsForGeo().add(GEO_KEY, new Point(point.lng(), point.lat()), member);
        redis.opsForZSet().add(SEEN_KEY, member, at.toEpochMilli());
    }

    @Override
    public List<NearbyRider> findNearbyOnline(GeoPoint center, double radiusKm, int limit) {
        GeoResults<RedisGeoCommands.GeoLocation<String>> results = redis.opsForGeo()
                .search(
                        GEO_KEY,
                        GeoReference.fromCoordinate(center.lng(), center.lat()),
                        new Distance(radiusKm, Metrics.KILOMETERS),
                        RedisGeoCommands.GeoSearchCommandArgs.newGeoSearchArgs()
                                .includeDistance()
                                .sortAscending()
                                .limit(limit));
        if (results == null || results.getContent().isEmpty()) {
            return List.of();
        }
        List<GeoResult<RedisGeoCommands.GeoLocation<String>>> content = results.getContent();
        Object[] ids = content.stream().map(r -> r.getContent().getName()).toArray();
        List<Double> lastSeen = redis.opsForZSet().score(SEEN_KEY, ids); // ZMSCORE, one round trip
        long cutoff = onlineCutoffMillis();

        List<NearbyRider> online = new ArrayList<>();
        for (int i = 0; i < content.size(); i++) {
            Double seen = lastSeen == null ? null : lastSeen.get(i);
            if (seen != null && seen >= cutoff) {
                online.add(new NearbyRider(
                        UUID.fromString((String) ids[i]), content.get(i).getDistance().getValue()));
            }
        }
        return online;
    }

    @Override
    public Optional<RiderPosition> find(UUID riderId) {
        String member = riderId.toString();
        List<Point> positions = redis.opsForGeo().position(GEO_KEY, member);
        Double seen = redis.opsForZSet().score(SEEN_KEY, member);
        if (positions == null || positions.isEmpty() || positions.get(0) == null || seen == null) {
            return Optional.empty();
        }
        Point p = positions.get(0);
        long seenMillis = seen.longValue();
        return Optional.of(new RiderPosition(
                riderId, new GeoPoint(p.getY(), p.getX()), Instant.ofEpochMilli(seenMillis), seenMillis >= onlineCutoffMillis()));
    }

    @Override
    public long countOnline() {
        Long count = redis.opsForZSet().count(SEEN_KEY, onlineCutoffMillis(), Double.MAX_VALUE);
        return count == null ? 0 : count;
    }

    /** Housekeeping only: queries already ignore stale riders. This keeps the GEO set small. */
    @Scheduled(fixedDelayString = "${app.location.cleanup-interval-ms:15000}")
    public void removeOfflineRiders() {
        Set<String> stale = redis.opsForZSet().rangeByScore(SEEN_KEY, 0, onlineCutoffMillis() - 1);
        if (stale == null || stale.isEmpty()) {
            return;
        }
        redis.opsForGeo().remove(GEO_KEY, stale.toArray(new String[0]));
        redis.opsForZSet().remove(SEEN_KEY, stale.toArray());
        log.debug("Removed {} offline riders from the location index", stale.size());
    }

    private long onlineCutoffMillis() {
        return clock.millis() - props.offlineAfter().toMillis();
    }
}
