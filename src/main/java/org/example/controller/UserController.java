package org.example.controller;

import lombok.RequiredArgsConstructor;
import org.example.model.User;
import org.example.service.UserService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/users")
@RequiredArgsConstructor
public class UserController {

    private final UserService userService;

    @PostMapping("/good")
    public ResponseEntity<Void> insertViaGoodDao(@RequestBody User user) {
        userService.insertViaGoodDao(user);
        return ResponseEntity.ok().build();
    }

    @PostMapping("/bad")
    public ResponseEntity<Void> insertViaBadDao(@RequestBody User user) {
        userService.insertViaBadDao(user);
        return ResponseEntity.ok().build();
    }
}