package demo.pi.web;

import javax.faces.component.UIComponent;
import javax.faces.context.FacesContext;
import javax.faces.convert.Converter;

import demo.pi.core.Money;

/** Shows a long count of cents as 1,234.56 (converter id piMoney). Output use only. */
public class MoneyConverter implements Converter {
    public Object getAsObject(FacesContext context, UIComponent component, String value) {
        return value;
    }

    public String getAsString(FacesContext context, UIComponent component, Object value) {
        if (value == null) {
            return "";
        }
        if (value instanceof Number) {
            return Money.format(((Number) value).longValue());
        }
        return value.toString();
    }
}
