package org.sugar.media.service.record;

import cn.hutool.core.convert.Convert;
import cn.hutool.core.util.StrUtil;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.sugar.media.beans.hooks.zlm.CommonBean;
import org.sugar.media.beans.hooks.zlm.StreamInfoBean;
import org.sugar.media.model.node.NodeModel;
import org.sugar.media.model.record.RecordModel;
import org.sugar.media.service.media.ZlmApiService;
import org.sugar.media.service.node.NodeService;

import java.io.File;
import java.util.List;
import java.util.Optional;

/**
 * 录像文件存储服务：统一封装录像文件的删除、存在性检查、大小获取与占用判定。
 *
 * <p>设计原则（对应需求「六、ZLM 录像文件删除」）：</p>
 * <ul>
 *   <li>根据 mediaServerId 找到对应 ZLM 节点，远程删除必须通过 ZLM API，不能用本机 File.delete()；</li>
 *   <li>按 filePath 精确解析出目录与文件名，逐文件删除，绝不删除整个目录、绝不模糊匹配；</li>
 *   <li>删除前判定录像是否正在录制或被观看，是则暂缓，等待下一轮；</li>
 *   <li>文件已不存在视为物理删除成功，允许清理数据库记录。</li>
 * </ul>
 */
@Service
@Slf4j
public class VideoRecordStorageService {

    @Resource
    private NodeService nodeService;

    @Resource
    private ZlmApiService zlmApiService;

    /** 删除结果 */
    public enum DeleteResult {
        /** 物理文件已删除或本就不存在，可清理数据库记录 */
        DELETED,
        /** 文件正在录制/被观看，本轮跳过 */
        IN_USE,
        /** 节点不可用或删除失败，保留数据库记录等待重试 */
        FAILED
    }

    /**
     * 删除一条录像记录对应的物理文件。
     *
     * @param record 录像记录
     * @return 删除结果
     */
    public DeleteResult delete(RecordModel record) {
        // 1. 定位 ZLM 节点
        NodeModel node = resolveNode(record);
        if (node == null) {
            log.warn("[录像清理] 节点不可用，跳过: recordId={}, mediaServerId={}",
                    record.getId(), record.getMediaServerId());
            return DeleteResult.FAILED;
        }

        // 2. 解析出精确的目录与文件名
        String folder = resolveFolder(record);
        String fileName = resolveFileName(record);
        if (StrUtil.isBlank(folder) || StrUtil.isBlank(fileName)) {
            log.warn("[录像清理] 文件路径不完整，跳过: recordId={}, filePath={}, fileName={}",
                    record.getId(), record.getFilePath(), record.getFileName());
            return DeleteResult.FAILED;
        }

        // 3. 占用判定：正在录制或被观看则暂缓
        if (isInUse(record, node)) {
            log.info("[录像清理] 录像正在录制/观看，本轮跳过: recordId={}, app={}, stream={}",
                    record.getId(), record.getApp(), record.getStream());
            return DeleteResult.IN_USE;
        }

        // 4. 调用 ZLM 精确删除
        CommonBean result = zlmApiService.deleteRecordFile(node, folder, fileName);
        if (result != null && Convert.toInt(result.getCode(), -1) == 0) {
            log.info("[录像清理] 物理文件删除成功: recordId={}, folder={}, fileName={}",
                    record.getId(), folder, fileName);
            return DeleteResult.DELETED;
        }

        // 5. 文件已不存在：ZLM 返回 code=-2 或消息含 "not exist" 时视为已删除
        if (isNotFoundResult(result)) {
            log.info("[录像清理] 物理文件已不存在，视为删除成功: recordId={}, folder={}, fileName={}, msg={}",
                    record.getId(), folder, fileName, result == null ? "" : result.getMsg());
            return DeleteResult.DELETED;
        }

        log.warn("[录像清理] 物理文件删除失败，保留数据库记录: recordId={}, folder={}, fileName={}, result={}",
                record.getId(), folder, fileName, result);
        return DeleteResult.FAILED;
    }

    /**
     * 检查录像文件是否存在（用于统计校准与删除前确认）。
     * 通过 ZLM getMP4RecordFile 按 app/stream 查询文件列表，精确匹配 fileName。
     */
    public boolean exists(RecordModel record) {
        NodeModel node = resolveNode(record);
        if (node == null) {
            return false;
        }
        String fileName = resolveFileName(record);
        if (StrUtil.isBlank(fileName)) {
            return false;
        }
        // customized_path 使用 folder 相对 www 的路径；这里取 filePath 中 www 之后的目录部分
        String customizedPath = resolveCustomizedPath(record);
        org.sugar.media.beans.hooks.zlm.RecordBean files =
                zlmApiService.getMp4File(node, record.getApp(), record.getStream(), null, customizedPath);
        if (files == null || files.getCode() == null || files.getCode() != 0
                || files.getData() == null || files.getData().getPaths() == null) {
            return false;
        }
        return files.getData().getPaths().stream().anyMatch(p -> p.endsWith(fileName));
    }

    /**
     * 判定录像是否仍被占用（正在录制 MP4 或有人观看）。
     * 通过 ZLM getMediaList 查询该 app/stream 的媒体源状态。
     */
    public boolean isInUse(RecordModel record, NodeModel node) {
        if (StrUtil.isBlank(record.getApp()) || StrUtil.isBlank(record.getStream())) {
            return false;
        }
        List<StreamInfoBean> mediaList =
                zlmApiService.getMediaList(null, record.getApp(), record.getStream(), node);
        if (mediaList == null || mediaList.isEmpty()) {
            return false;
        }
        for (StreamInfoBean info : mediaList) {
            if (info.isRecordingMP4() || info.getTotalReaderCount() > 0) {
                return true;
            }
        }
        return false;
    }

    /** 按 mediaServerId 定位节点 */
    private NodeModel resolveNode(RecordModel record) {
        if (StrUtil.isBlank(record.getMediaServerId())) {
            return null;
        }
        Optional<NodeModel> node = nodeService.getNode(Convert.toLong(record.getMediaServerId(), -1L));
        return node.orElse(null);
    }

    /**
     * 解析录像文件所在目录。
     * RecordModel.filePath 是 ZLM 回调中的完整路径，取其父目录作为 folder。
     */
    private String resolveFolder(RecordModel record) {
        if (StrUtil.isNotBlank(record.getFolder())) {
            return normalizeFolder(record.getFolder());
        }
        String filePath = record.getFilePath();
        if (StrUtil.isBlank(filePath)) {
            return null;
        }
        File file = new File(filePath);
        String parent = file.getParent();
        return StrUtil.isBlank(parent) ? null : normalizeFolder(parent);
    }

    /** 解析录像文件名：优先 fileName 字段，否则从 filePath 取文件名 */
    private String resolveFileName(RecordModel record) {
        if (StrUtil.isNotBlank(record.getFileName())) {
            return new File(record.getFileName()).getName();
        }
        String filePath = record.getFilePath();
        if (StrUtil.isBlank(filePath)) {
            return null;
        }
        return new File(filePath).getName();
    }

    /** 解析 customized_path：取 www 之后的目录，供 getMp4File 精确查询 */
    private String resolveCustomizedPath(RecordModel record) {
        String filePath = record.getFilePath();
        if (StrUtil.isBlank(filePath)) {
            return null;
        }
        int idx = filePath.indexOf(ZlmApiService.savePathPrefix);
        if (idx >= 0) {
            String after = filePath.substring(idx + ZlmApiService.savePathPrefix.length());
            File file = new File(after);
            String parent = file.getParent();
            return StrUtil.isBlank(parent) ? null : parent.replace('\\', '/');
        }
        return null;
    }

    /** 统一目录分隔符与首尾斜杠 */
    private String normalizeFolder(String folder) {
        return folder.replace('\\', '/');
    }

    /** 判断 ZLM 返回是否表示「文件不存在」 */
    private boolean isNotFoundResult(CommonBean result) {
        if (result == null) {
            return false;
        }
        int code = Convert.toInt(result.getCode(), -1);
        if (code == -2) {
            return true;
        }
        String msg = StrUtil.blankToDefault(result.getMsg(), "").toLowerCase();
        return msg.contains("not exist") || msg.contains("不存在") || msg.contains("no such file");
    }
}
