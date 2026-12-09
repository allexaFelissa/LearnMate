package com.learnmate.app.ui.auth;

import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.view.inputmethod.EditorInfo;

import androidx.appcompat.app.AppCompatActivity;

import com.learnmate.app.core.utils.UiUtils;
import com.learnmate.app.core.utils.UserSessionManager;
import com.learnmate.app.databinding.ActivityLoginBinding;
import com.learnmate.app.ui.dashboard.DashboardActivity;

public class LoginActivity extends AppCompatActivity {

    private ActivityLoginBinding binding;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        if (UserSessionManager.isLoggedIn(this)) {
            openDashboard();
            return;
        }

        binding = ActivityLoginBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());
        UiUtils.applyGradientHeaderInsets(binding.rootContainer, binding.headerContainer, binding.scrollContainer);

        binding.btnLogin.setOnClickListener(v -> attemptLogin());
        binding.etPassword.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                attemptLogin();
                return true;
            }
            return false;
        });
    }

    private void attemptLogin() {
        String username = binding.etUsername.getText().toString().trim();
        String password = binding.etPassword.getText().toString().trim();

        if (username.isEmpty()) {
            showError("Please enter your username.");
            binding.etUsername.requestFocus();
            return;
        }
        if (password.isEmpty()) {
            showError("Please enter your password.");
            binding.etPassword.requestFocus();
            return;
        }

        binding.tvLoginError.setVisibility(View.GONE);
        UserSessionManager.login(this, username);
        openDashboard();
    }

    private void showError(String message) {
        binding.tvLoginError.setText(message);
        binding.tvLoginError.setVisibility(View.VISIBLE);
    }

    private void openDashboard() {
        Intent intent = new Intent(this, DashboardActivity.class);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        startActivity(intent);
        finish();
    }
}
