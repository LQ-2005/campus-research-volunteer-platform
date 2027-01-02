package org.yanyuan.volunteer.match.controller;

import static org.yanyuan.volunteer.application.dto.ApplicationResult.error;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.yanyuan.volunteer.account.service.AuthService;
import org.yanyuan.volunteer.application.dto.ApplicationResult;
import org.yanyuan.volunteer.match.dto.PageOfMatches;
import org.yanyuan.volunteer.match.service.MatchService;

@RestController
public class MatchController {
    private static final Logger log = LoggerFactory.getLogger(MatchController.class);
    private final MatchService matches;
    private final boolean enabled;

    public MatchController(MatchService matches, @Value("${app.match.enabled}") boolean enabled) {
        this.matches = matches;
        this.enabled = enabled;
    }

    @Operation(operationId = "listMatches", summary = "MATCH-01 查看匹配推荐", tags = "匹配与报名")
    @ApiResponse(responseCode = "200", content = @Content(schema =
            @Schema(implementation = PageOfMatches.class)))
    @GetMapping("/api/v1/me/matches")
    public ResponseEntity<?> listMyMatches(@CookieValue(name = "YY_SESSION", required = false) String token,
            @Parameter(schema = @Schema(minimum = "1")) @RequestParam(defaultValue = "1") int page,
            @Parameter(schema = @Schema(minimum = "1", maximum = "20")) @RequestParam(defaultValue = "20") int size) {
        if (!enabled) return missing();
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(matches.listMatches(token, page, size));
    }

    private ResponseEntity<?> missing() {
        return response(error(404, "RESOURCE_NOT_FOUND", "资源不存在"));
    }

    @ExceptionHandler(AuthService.UnauthenticatedException.class)
    ResponseEntity<?> unauthenticated() {
        return response(error(401, "UNAUTHENTICATED", "请重新登录"));
    }

    @ExceptionHandler(MatchService.ForbiddenException.class)
    ResponseEntity<?> forbidden() {
        return response(error(403, "FORBIDDEN", "仅参与者可查看匹配推荐"));
    }

    @ExceptionHandler(MatchService.InvalidQueryException.class)
    ResponseEntity<?> invalidQuery(MatchService.InvalidQueryException ex) {
        return response(error(422, "FIELD_INVALID", "查询参数无效", ex.field(), java.util.List.of()));
    }

    @ExceptionHandler(Exception.class)
    ResponseEntity<?> failed(Exception ex) {
        var result = error(500, "INTERNAL_ERROR", "推荐处理失败，请稍后重试");
        log.error("Match request failed, traceId={}, exception={}",
                ((ApplicationResult.ErrorBody) result.body()).traceId(), ex.getClass().getName());
        return response(result);
    }

    private ResponseEntity<?> response(ApplicationResult result) {
        var builder = ResponseEntity.status(result.status()).cacheControl(CacheControl.noStore());
        if (result.status() == 429) builder.header("Retry-After", "60");
        return builder.body(result.body());
    }
}
