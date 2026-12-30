package cn.edu.nuist.canteen.catalog;

import java.util.List;
import java.util.Optional;

import cn.edu.nuist.canteen.catalog.Catalog.Stall;
import org.springframework.stereotype.Service;

@Service
class StallQueries {
    private final CatalogMapper catalog;
    private final Optional<WaitingDinersCache> cache;

    StallQueries(CatalogMapper catalog, Optional<WaitingDinersCache> cache) {
        this.catalog = catalog;
        this.cache = cache;
    }

    List<Stall> forCanteen(long canteenId) {
        var stalls = catalog.findStalls(canteenId);
        if (stalls.isEmpty()) return List.of();
        var ids = stalls.stream().map(Catalog.StallInfo::id).toList();
        var counts = cache.map(c -> c.counts(ids))
                .orElseGet(() -> WaitingDinersCache.load(catalog, ids));
        return stalls.stream().map(s -> s.withWaitingDiners(counts.get(s.id()))).toList();
    }

    Stall forMenu(long stallId) {
        if (cache.isEmpty()) return catalog.findStall(stallId);
        var info = catalog.findStallInfo(stallId);
        if (info == null) return null;
        return info.withWaitingDiners(cache.get().counts(List.of(stallId)).get(stallId));
    }
}
