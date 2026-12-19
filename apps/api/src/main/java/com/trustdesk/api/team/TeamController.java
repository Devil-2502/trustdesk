package com.trustdesk.api.team;

import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import jakarta.validation.Valid;

/** Thành viên công ty. Chỉ OWNER được thêm, đổi vai trò hoặc xoá. */
@RestController
@RequestMapping("/api/team/members")
public class TeamController {

    private final TeamService team;

    public TeamController(TeamService team) {
        this.team = team;
    }

    @GetMapping
    public List<MemberResponse> list() {
        return team.list();
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public MemberResponse add(@Valid @RequestBody AddMemberRequest request) {
        return team.add(request);
    }

    @PutMapping("/{userId}")
    public MemberResponse changeRole(@PathVariable Long userId, @Valid @RequestBody ChangeRoleRequest request) {
        return team.changeRole(userId, request);
    }

    @DeleteMapping("/{userId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void remove(@PathVariable Long userId) {
        team.remove(userId);
    }
}
