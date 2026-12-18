package demo.pi.web;

import java.util.Date;

import javax.faces.component.UIComponent;
import javax.faces.context.FacesContext;
import javax.faces.convert.Converter;

import demo.pi.core.Clock;

/** Shows a Date as yyyy-mm-dd in UTC (converter id piDate). Output use only. */
public class DateConverter implements Converter {
    public Object getAsObject(FacesContext context, UIComponent component, String value) {
        return value;
    }

    public String getAsString(FacesContext context, UIComponent component, Object value) {
        if (value == null) {
            return "";
        }
        if (value instanceof Date) {
            return Clock.formatDate((Date) value);
        }
        return value.toString();
    }
}
