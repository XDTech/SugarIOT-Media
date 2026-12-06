package org.sugar.media.repository.gb;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.stereotype.Repository;
import org.sugar.media.model.gb.GbPlatformChannelModel;

import java.util.List;

/**
 * (GbPlatformChannel)
 *
 * @author Tobin
 * @since 2026-09-13 12:24:56
 */
@Repository
public interface GbPlatformChannelRepo extends JpaRepository<GbPlatformChannelModel, Long>, JpaSpecificationExecutor<GbPlatformChannelModel> {

}
