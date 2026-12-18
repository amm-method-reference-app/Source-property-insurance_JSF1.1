package demo.pi.web;

import java.util.Date;

import javax.faces.component.UIComponent;
import javax.faces.context.FacesContext;
import javax.faces.convert.Converter;

import demo.pi.core.Clock;

/** Shows a Date as yyyy-mm-dd hh:mm:ss UTC (converter id piStamp). Output use only. */
public class StampConverter implements Converter {
    public Object getAsObject(FacesContext context, UIComponent component, String value) {
        return value;
    }

    public String getAsString(FacesContext context, UIComponent component, Object value) {
        if (value == null) {
            return "";
        }
        if (value instanceof Date) {
            return Clock.formatStamp((Date) value);
        }
        return value.toString();
    }
}
