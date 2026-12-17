package com.metaarch.orgaccess.auth;

import com.metaarch.orgaccess.customer.CustomerAuthService;
import com.metaarch.orgaccess.customer.CustomerAuthController;
import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.BadCredentialsException;

import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class AuthControllerLoginCompatibilityTest {
  private final AuthService authService = mock(AuthService.class);
  private final CustomerAuthService customers = mock(CustomerAuthService.class);
  private final AuthController controller = new AuthController(authService, customers);
  private final HttpServletRequest request = mock(HttpServletRequest.class);

  @Test void legacyLoginFallsBackToCurrentAccountStoreForUsernameLogin() {
    LoginRequest input = new LoginRequest("admin", "password123");
    when(request.getRemoteAddr()).thenReturn("127.0.0.1");
    when(authService.authenticate(input)).thenThrow(new BadCredentialsException("bad credentials"));
    Object expected = new Object();
    when(customers.login(any(CustomerAuthController.Login.class))).thenReturn(expected);

    Object actual = controller.login(input, request);

    assertSame(expected, actual);
    verify(customers).rate("ip:127.0.0.1", 60);
    verify(customers).rate("legacy-login:admin", 10);
    verify(customers).login(argThat(login -> login.email().equals("admin") && login.password().equals("password123")));
  }

  @Test void legacyLoginKeepsStaffAuthenticationErrorWhenRequestCannotFallback() {
    LoginRequest input = new LoginRequest(null, "password123");
    when(request.getRemoteAddr()).thenReturn("127.0.0.1");
    BadCredentialsException expected = new BadCredentialsException("bad credentials");
    when(authService.authenticate(input)).thenThrow(expected);

    assertSame(expected, assertThrows(BadCredentialsException.class, () -> controller.login(input, request)));
    verify(customers, never()).login(any(CustomerAuthController.Login.class));
  }
}
