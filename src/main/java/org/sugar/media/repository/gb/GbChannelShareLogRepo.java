package org.sugar.media.repository.gb;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;
import org.sugar.media.model.gb.GbChannelShareLogModel;

@Repository
public interface GbChannelShareLogRepo extends JpaRepository<GbChannelShareLogModel, Long> {
}
