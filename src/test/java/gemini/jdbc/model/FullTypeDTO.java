package gemini.jdbc.model;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

public class FullTypeDTO {
    private Integer id;
    private String textVal;
    private BigDecimal decimalVal;
    private LocalDateTime dateTimeVal;
    private LocalDate dateOnlyVal;
    private Boolean active;
    private Long bigIntVal;

    public FullTypeDTO() {} // Requerido por MethodHandle

    // Getters y Setters...
    public Integer getId() { return id; }
    public void setId(Integer id) { this.id = id; }
    public String getTextVal() { return textVal; }
    public void setTextVal(String textVal) { this.textVal = textVal; }
    public BigDecimal getDecimalVal() { return decimalVal; }
    public void setDecimalVal(BigDecimal decimalVal) { this.decimalVal = decimalVal; }
    public LocalDateTime getDateTimeVal() { return dateTimeVal; }
    public void setDateTimeVal(LocalDateTime dateTimeVal) { this.dateTimeVal = dateTimeVal; }
    public LocalDate getDateOnlyVal() { return dateOnlyVal; }
    public void setDateOnlyVal(LocalDate dateOnlyVal) { this.dateOnlyVal = dateOnlyVal; }
    public Boolean getActive() { return active; }
    public void setActive(Boolean active) { this.active = active; }
    public Long getBigIntVal() { return bigIntVal; }
    public void setBigIntVal(Long bigIntVal) { this.bigIntVal = bigIntVal; }
}
