<%@ page contentType="text/html; charset=UTF-8" pageEncoding="UTF-8" %>
<%@ taglib uri="http://java.sun.com/jsf/html" prefix="h" %>
<%@ taglib uri="http://java.sun.com/jsf/core" prefix="f" %>
<% String pageTitle = "Sign in"; %>
<f:view>
<%@ include file="/includes/header.jspf" %>
<h:outputText value="#{loginBean.reasonText}" styleClass="msg-warn" rendered="#{loginBean.reasonText != ''}"/>
<h:messages styleClass="messages" infoClass="msg-info" warnClass="msg-warn" errorClass="msg-error" showSummary="true" showDetail="false"/>

<div class="login-box">
<p>This is a demonstration system. Sign in with a demo account listed in the operations guide.</p>
<h:form id="loginForm">
<h:inputHidden value="#{sessionBean.formToken}"/>
<h:panelGrid columns="2" styleClass="form" columnClasses="lbl,txt">
<h:outputLabel for="username" value="User name"/>
<h:inputText id="username" value="#{loginBean.username}" size="24" maxlength="40"/>
<h:outputLabel for="password" value="Password"/>
<h:inputSecret id="password" value="#{loginBean.password}" size="24" maxlength="100" redisplay="false"/>
</h:panelGrid>
<h:commandButton id="signin" value="Sign in" action="#{loginBean.login}" styleClass="btn"/>
</h:form>
<p class="note">After <h:outputText value="#{sessionBean.idleMinutes}"/> minutes without activity you are signed out.</p>
</div>
<%@ include file="/includes/footer.jspf" %>
</f:view>
