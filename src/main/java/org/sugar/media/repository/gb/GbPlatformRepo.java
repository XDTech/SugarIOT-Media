package org.sugar.media.repository.gb;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.stereotype.Repository;
import org.sugar.media.model.gb.GbPlatformModel;

import java.util.List;

/**
 * (GbPlatform)
 *
 * @author Tobin
 * @since 2026-09-11 09:09:00
 */
@Repository
public interface GbPlatformRepo extends JpaRepository<GbPlatformModel, Long>, JpaSpecificationExecutor<GbPlatformModel> {

}
