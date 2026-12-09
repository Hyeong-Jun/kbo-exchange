package com.kboexchange.api.auth.controller;

import com.kboexchange.api.auth.dto.SignupRequest;
import com.kboexchange.api.auth.dto.SignupResponse;
import com.kboexchange.api.auth.service.SignupFlowService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/** POST /api/signup — 약관 동의 화면(USR-01)의 '가입 완료'. */
@RestController
public class SignupController {

    private final SignupFlowService signupFlowService;

    public SignupController(SignupFlowService signupFlowService) {
        this.signupFlowService = signupFlowService;
    }

    @PostMapping("/api/signup")
    public ResponseEntity<SignupResponse> signUp(@RequestBody @Valid SignupRequest body,
                                                 HttpServletRequest request,
                                                 HttpServletResponse response) {
        SignupResponse result = signupFlowService.signUp(body, request, response);
        return ResponseEntity.status(HttpStatus.CREATED).body(result);
    }
}
