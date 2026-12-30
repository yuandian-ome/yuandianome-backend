package cn.iocoder.yudao.module.ome.controller.app.media.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.util.List;

@Schema(description = "用户 App - 回看媒体分页")
@Data
public class AppOmeMediaReplayPageRespVO {

    @Schema(description = "当前页数据")
    private List<AppOmeMediaReplayRespVO> items;

    @Schema(description = "下一页游标，hasMore=false 时为空")
    private String nextCursor;

    @Schema(description = "是否还有下一页")
    private Boolean hasMore;
}
