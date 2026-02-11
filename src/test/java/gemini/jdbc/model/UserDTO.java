package gemini.jdbc.model;

import java.io.Serializable;
import java.time.LocalDateTime;

public class UserDTO implements Serializable {
    // El Core mapeará "USER_ID" a userId, "USER_NAME" a userName, etc.
    private Long userId;
    private String userName;
    private String email;
    private LocalDateTime createdAt;
    private String status;

    public UserDTO() {} // Obligatorio para el constructor MethodHandle

    // Getters y Setters
    public Long getUserId() { return userId; }
    public void setUserId(Long userId) { this.userId = userId; }
    public String getUserName() { return userName; }
    public void setUserName(String userName) { this.userName = userName; }
    public String getEmail() { return email; }
    public void setEmail(String email) { this.email = email; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
}
