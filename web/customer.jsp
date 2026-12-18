<%@ page contentType="text/html; charset=UTF-8" pageEncoding="UTF-8" %>
<%@ taglib uri="http://java.sun.com/jsf/html" prefix="h" %>
<%@ taglib uri="http://java.sun.com/jsf/core" prefix="f" %>
<% String pageTitle = "Customer"; %>
<f:view>
<%@ include file="/includes/header.jspf" %>
<h:outputText value="#{customerBean.readyDetail}"/>
<h:messages styleClass="messages" infoClass="msg-info" warnClass="msg-warn" errorClass="msg-error" showSummary="true" showDetail="false"/>

<h:outputText value="No customer is selected. Find one on the customers page." styleClass="empty" rendered="#{customerBean.detail == null}"/>
<h:outputLink value="customers.faces" rendered="#{customerBean.detail == null}"><h:outputText value="Go to the customers page"/></h:outputLink>

<h:panelGroup rendered="#{customerBean.detail != null}">
<h:panelGrid columns="2" styleClass="props" columnClasses="lbl,num">
<h:outputText value="Customer number"/>
<h:outputText value="#{customerBean.detail['customer_no']}"/>
<h:outputText value="Name"/>
<h:outputText value="#{customerBean.detail['first_name']} #{customerBean.detail['last_name']}"/>
<h:outputText value="Status"/>
<h:outputText value="#{customerBean.detail['status_code']}"/>
<h:outputText value="Created"/>
<h:outputText value="#{customerBean.detail['created_at']}"><f:converter converterId="piStamp"/></h:outputText>
</h:panelGrid>

<h:panelGroup rendered="#{sessionBean.perm['customer.write']}">
<h:outputText value="Edit details" styleClass="sec"/>
<h:form id="editForm">
<h:inputHidden value="#{sessionBean.formToken}"/>
<h:panelGrid columns="2" styleClass="form" columnClasses="lbl,txt">
<h:outputLabel for="eLast" value="Last name"/>
<h:inputText id="eLast" value="#{customerBean.edit['last_name']}" size="30" maxlength="60"/>
<h:outputLabel for="eFirst" value="First name"/>
<h:inputText id="eFirst" value="#{customerBean.edit['first_name']}" size="30" maxlength="60"/>
<h:outputLabel for="eEmail" value="Email"/>
<h:inputText id="eEmail" value="#{customerBean.edit['email']}" size="34" maxlength="120"/>
<h:outputLabel for="ePhone" value="Phone"/>
<h:inputText id="ePhone" value="#{customerBean.edit['phone']}" size="16" maxlength="20"/>
<h:outputLabel for="eAddr" value="Address"/>
<h:inputText id="eAddr" value="#{customerBean.edit['address1']}" size="40" maxlength="100"/>
<h:outputLabel for="eCity" value="City"/>
<h:inputText id="eCity" value="#{customerBean.edit['city']}" size="24" maxlength="60"/>
<h:outputLabel for="eState" value="State (two letters)"/>
<h:inputText id="eState" value="#{customerBean.edit['state_code']}" size="3" maxlength="2"/>
<h:outputLabel for="ePostal" value="Postal code"/>
<h:inputText id="ePostal" value="#{customerBean.edit['postal_code']}" size="10" maxlength="10"/>
<h:outputLabel for="eStatus" value="Status"/>
<h:selectOneMenu id="eStatus" value="#{customerBean.edit['status_code']}">
<f:selectItem itemValue="ACTIVE" itemLabel="ACTIVE"/>
<f:selectItem itemValue="INACTIVE" itemLabel="INACTIVE"/>
</h:selectOneMenu>
</h:panelGrid>
<h:commandButton id="save" value="Save customer" action="#{customerBean.update}" styleClass="btn"/>
</h:form>
</h:panelGroup>

<h:outputText value="Properties" styleClass="sec"/>
<h:outputText value="This customer has no properties yet." styleClass="empty" rendered="#{empty customerBean.properties}"/>
<h:dataTable id="props" value="#{customerBean.properties}" var="p" styleClass="grid" rowClasses="odd,even" rendered="#{not empty customerBean.properties}">
<h:column>
<f:facet name="header"><h:outputText value="Address"/></f:facet>
<h:outputText value="#{p['address1']}"/>
</h:column>
<h:column>
<f:facet name="header"><h:outputText value="City"/></f:facet>
<h:outputText value="#{p['city']} #{p['state_code']} #{p['postal_code']}"/>
</h:column>
<h:column>
<f:facet name="header"><h:outputText value="Construction"/></f:facet>
<h:outputText value="#{p['construction_code']}"/>
</h:column>
<h:column>
<f:facet name="header"><h:outputText value="Built"/></f:facet>
<h:outputText value="#{p['year_built']}"/>
</h:column>
<h:column>
<f:facet name="header"><h:outputText value="Sq ft"/></f:facet>
<h:outputText value="#{p['sq_ft']}"/>
</h:column>
<h:column>
<f:facet name="header"><h:outputText value="Prot. class"/></f:facet>
<h:outputText value="#{p['protection_class']}"/>
</h:column>
<h:column>
<f:facet name="header"><h:outputText value="Flood"/></f:facet>
<h:outputText value="#{p['flood_zone']}"/>
</h:column>
<h:column>
<f:facet name="header"><h:outputText value="Insured value"/></f:facet>
<h:outputText value="#{p['tiv_cents']}" styleClass="num"><f:converter converterId="piMoney"/></h:outputText>
</h:column>
<h:column>
<f:facet name="header"><h:outputText value="Quote"/></f:facet>
<h:outputLink value="policy.faces" rendered="#{sessionBean.perm['policy.write']}">
<f:param name="customer" value="#{customerBean.detail['customer_id']}"/>
<f:param name="property" value="#{p['property_id']}"/>
<h:outputText value="Start a quote"/>
</h:outputLink>
</h:column>
</h:dataTable>

<h:panelGroup rendered="#{sessionBean.perm['customer.write']}">
<h:outputText value="Add a property" styleClass="sec"/>
<h:form id="propForm">
<h:inputHidden value="#{sessionBean.formToken}"/>
<h:panelGrid columns="2" styleClass="form" columnClasses="lbl,txt">
<h:outputLabel for="pAddr" value="Address"/>
<h:inputText id="pAddr" value="#{customerBean.propForm['address1']}" size="40" maxlength="100"/>
<h:outputLabel for="pCity" value="City"/>
<h:inputText id="pCity" value="#{customerBean.propForm['city']}" size="24" maxlength="60"/>
<h:outputLabel for="pState" value="State (two letters)"/>
<h:inputText id="pState" value="#{customerBean.propForm['state_code']}" size="3" maxlength="2"/>
<h:outputLabel for="pPostal" value="Postal code"/>
<h:inputText id="pPostal" value="#{customerBean.propForm['postal_code']}" size="10" maxlength="10"/>
<h:outputLabel for="pCons" value="Construction"/>
<h:selectOneMenu id="pCons" value="#{customerBean.propForm['construction_code']}">
<f:selectItem itemValue="FRAME" itemLabel="FRAME"/>
<f:selectItem itemValue="MASONRY" itemLabel="MASONRY"/>
<f:selectItem itemValue="STEEL" itemLabel="STEEL"/>
<f:selectItem itemValue="MIXED" itemLabel="MIXED"/>
</h:selectOneMenu>
<h:outputLabel for="pYear" value="Year built (1800 to 2030)"/>
<h:inputText id="pYear" value="#{customerBean.propForm['year_built']}" size="6" maxlength="4"/>
<h:outputLabel for="pSqft" value="Square feet"/>
<h:inputText id="pSqft" value="#{customerBean.propForm['sq_ft']}" size="8" maxlength="8"/>
<h:outputLabel for="pProt" value="Protection class (1 to 10)"/>
<h:inputText id="pProt" value="#{customerBean.propForm['protection_class']}" size="4" maxlength="2"/>
<h:outputLabel for="pTiv" value="Total insured value (for example 250000.00)"/>
<h:inputText id="pTiv" value="#{customerBean.propForm['tiv']}" size="14" maxlength="16"/>
<h:outputLabel for="pFlood" value="Flood zone"/>
<h:selectOneMenu id="pFlood" value="#{customerBean.propForm['flood_zone']}">
<f:selectItem itemValue="X" itemLabel="X"/>
<f:selectItem itemValue="A" itemLabel="A"/>
<f:selectItem itemValue="B" itemLabel="B"/>
<f:selectItem itemValue="C" itemLabel="C"/>
</h:selectOneMenu>
</h:panelGrid>
<h:commandButton id="addProp" value="Add property" action="#{customerBean.addProperty}" styleClass="btn"/>
</h:form>
</h:panelGroup>

<h:outputText value="Policies" styleClass="sec"/>
<h:outputText value="No policies." styleClass="empty" rendered="#{empty customerBean.policies}"/>
<h:dataTable id="pols" value="#{customerBean.policies}" var="r" styleClass="grid" rowClasses="odd,even" rendered="#{not empty customerBean.policies}">
<h:column>
<f:facet name="header"><h:outputText value="Policy"/></f:facet>
<h:outputLink value="policy.faces">
<f:param name="id" value="#{r['policy_id']}"/>
<h:outputText value="#{r['policy_no']}"/>
</h:outputLink>
</h:column>
<h:column>
<f:facet name="header"><h:outputText value="Status"/></f:facet>
<h:outputText value="#{r['status_code']}"/>
</h:column>
<h:column>
<f:facet name="header"><h:outputText value="Effective"/></f:facet>
<h:outputText value="#{r['effective_on']}"><f:converter converterId="piDate"/></h:outputText>
</h:column>
<h:column>
<f:facet name="header"><h:outputText value="Expires"/></f:facet>
<h:outputText value="#{r['expires_on']}"><f:converter converterId="piDate"/></h:outputText>
</h:column>
<h:column>
<f:facet name="header"><h:outputText value="Premium"/></f:facet>
<h:outputText value="#{r['premium_cents']}" styleClass="num"><f:converter converterId="piMoney"/></h:outputText>
</h:column>
</h:dataTable>

<h:outputText value="Claims" styleClass="sec"/>
<h:outputText value="No claims." styleClass="empty" rendered="#{empty customerBean.claims}"/>
<h:dataTable id="clms" value="#{customerBean.claims}" var="c" styleClass="grid" rowClasses="odd,even" rendered="#{not empty customerBean.claims}">
<h:column>
<f:facet name="header"><h:outputText value="Claim"/></f:facet>
<h:outputLink value="claim.faces" rendered="#{sessionBean.perm['claim.read']}">
<f:param name="id" value="#{c['claim_id']}"/>
<h:outputText value="#{c['claim_no']}"/>
</h:outputLink>
<h:outputText value="#{c['claim_no']}" rendered="#{not sessionBean.perm['claim.read']}"/>
</h:column>
<h:column>
<f:facet name="header"><h:outputText value="Policy"/></f:facet>
<h:outputText value="#{c['policy_no']}"/>
</h:column>
<h:column>
<f:facet name="header"><h:outputText value="Loss date"/></f:facet>
<h:outputText value="#{c['loss_on']}"><f:converter converterId="piDate"/></h:outputText>
</h:column>
<h:column>
<f:facet name="header"><h:outputText value="Cause"/></f:facet>
<h:outputText value="#{c['cause_code']}"/>
</h:column>
<h:column>
<f:facet name="header"><h:outputText value="Status"/></f:facet>
<h:outputText value="#{c['status_code']}"/>
</h:column>
</h:dataTable>

<h:outputText value="Documents" styleClass="sec"/>
<h:outputText value="No documents." styleClass="empty" rendered="#{empty customerBean.documents}"/>
<h:dataTable id="docs" value="#{customerBean.documents}" var="d" styleClass="grid" rowClasses="odd,even" rendered="#{not empty customerBean.documents}">
<h:column>
<f:facet name="header"><h:outputText value="File"/></f:facet>
<h:outputLink value="export">
<f:param name="doc" value="#{d['document_id']}"/>
<h:outputText value="#{d['file_name']}"/>
</h:outputLink>
</h:column>
<h:column>
<f:facet name="header"><h:outputText value="Type"/></f:facet>
<h:outputText value="#{d['content_type']}"/>
</h:column>
<h:column>
<f:facet name="header"><h:outputText value="Bytes"/></f:facet>
<h:outputText value="#{d['size_bytes']}" styleClass="num"/>
</h:column>
<h:column>
<f:facet name="header"><h:outputText value="Uploaded"/></f:facet>
<h:outputText value="#{d['uploaded_at']}"><f:converter converterId="piStamp"/></h:outputText>
</h:column>
</h:dataTable>
<h:outputLink value="documents.faces" rendered="#{sessionBean.perm['customer.read']}">
<f:param name="customer" value="#{customerBean.detail['customer_id']}"/>
<h:outputText value="Upload a document or create a letter"/>
</h:outputLink>
</h:panelGroup>
<%@ include file="/includes/footer.jspf" %>
</f:view>
