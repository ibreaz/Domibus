import { HttpClient, HttpHeaders, HttpParams } from '@angular/common/http';
import {AlertService} from 'app/common/alert/alert.service';
import {Injectable} from '@angular/core';

@Injectable()
export class PropertiesService {
  static readonly PROPERTIES_URL: string = 'rest/internal/admin/configuration/properties';
  static readonly PUBLIC_PROPERTIES_URL: string = 'rest/internal/user/configuration/properties';
  static readonly SECURITY_PROFILES_ACTIVE: string = 'domibus.security.profiles.active';

  regularExpressions: Map<string, RegExp> = new Map<string, RegExp>();

  constructor(private http: HttpClient, private alertService: AlertService) {
  }

  async loadPropertyTypes(): Promise<any> {
    const types = await this.http.get<any[]>(PropertiesService.PROPERTIES_URL + '/metadata/types').toPromise();
    const result = new Map(types.filter(el => el.regularExpression != null).map(i => [i.name, new RegExp(i.regularExpression)]));
    this.regularExpressions = result;
  }

  async getProperty(propName: string): Promise<PropertyModel> {
    const result = await this.http.get<PropertyModel>(PropertiesService.PROPERTIES_URL + '/' + propName).toPromise();
    return result;
  }

  async getListedProperty(propName: string, isDomain: boolean = true): Promise<PropertyModel> {
    let searchParams = new HttpParams();
    if (propName && propName.trim()) {
      searchParams = searchParams.append('name', propName.trim());
    }
    if (!isDomain) {
      searchParams = searchParams.append('showDomain', isDomain.toString());
    }
    searchParams = searchParams.append('pageSize', '1');
    searchParams = searchParams.append('page', '0');

    const res = await this.http.get<PropertyListModel>(PropertiesService.PROPERTIES_URL, {params: searchParams}).toPromise();
    return res.count > 0 ? res.items[0] : null;
  }

  async getChildrenPropertyMetadata(parentPropertyName: string): Promise<ChildPropertyMetadataModel[]> {
    return this.http.get<ChildPropertyMetadataModel[]>(PropertiesService.PROPERTIES_URL + '/' + parentPropertyName + '/children').toPromise();
  }

  async getPublicProperty(propName: string): Promise<PropertyModel> {
    const result = await this.http.get<PropertyModel>(PropertiesService.PUBLIC_PROPERTIES_URL + '/' + propName).toPromise();
    return result;
  }

  async getDomainOrGlobalPropertyValue(propName: string, isDomain: boolean): Promise<string> {
    let searchParams = new HttpParams();
    if (propName && propName.trim()) {
      searchParams = searchParams.append('name', propName.trim());
    }
    if (!isDomain) {
      searchParams = searchParams.append('showDomain', isDomain.toString());
    }
    searchParams = searchParams.append('pageSize', '1');
    searchParams = searchParams.append('page', '0');

    const res = await this.http.get<PropertyListModel>(PropertiesService.PROPERTIES_URL, {params: searchParams}).toPromise();
    return res.count > 0 ? res.items[0].value : null;
  }

  async updateProperty(prop: any, isDomain: boolean = true): Promise<void> {
    await this.validateValue(prop);
    const payload = JSON.stringify(prop.value);
    const headers = new HttpHeaders({'Content-Type': 'application/json; charset=utf-8', 'force-refresh': 'true'});
    const options = {params: {isDomain: isDomain.toString()}, headers: headers};

    return this.http.put(PropertiesService.PROPERTIES_URL + '/' + prop.name, payload, options)
      .map(() => {
      }).toPromise()
  }

  async createChildProperties(parentPropertyName: string,
                              payload: ChildPropertiesCreateModel,
                              isDomain: boolean = true): Promise<PropertyModel[]> {
    await this.validateChildPropertyValues(parentPropertyName, payload);

    const headers = new HttpHeaders({'Content-Type': 'application/json; charset=utf-8', 'force-refresh': 'true'});
    const options = {params: {isDomain: isDomain.toString()}, headers: headers};
    return this.http.post<PropertyModel[]>(PropertiesService.PROPERTIES_URL + '/' + parentPropertyName + '/children', payload, options).toPromise();
  }

  async deleteChildProperties(parentPropertyName: string, suffix: string, isDomain: boolean = true): Promise<void> {
    const headers = new HttpHeaders({'force-refresh': 'true'});
    const options = {params: {isDomain: isDomain.toString()}, headers: headers};
    return this.http.delete<void>(PropertiesService.PROPERTIES_URL + '/' + parentPropertyName + '/children/' + suffix, options).toPromise();
  }

  async validateValue(prop) {
    const validationEnabled = await this.isPropertyValidationEnabled();
    if (!validationEnabled) {
      return;
    }
    const propType = prop.type;
    const regexp = this.regularExpressions.get(propType);
    if (!regexp) {
      return;
    }

    if (!regexp.test(prop.value)) {
      throw new Error(`Value '${prop.value}' for property '${prop.name}' is not of type '${prop.type}'`);
    }
  }

  async validateChildPropertyValues(parentPropertyName: string, payload: ChildPropertiesCreateModel) {
    if (!payload || !payload.properties || !payload.properties.length) {
      return;
    }

    for (const property of payload.properties) {
      await this.validateValue({
        name: parentPropertyName + '.' + payload.suffix + '.' + property.name,
        type: property.type,
        value: property.value,
      });
    }
  }

  async getUploadSizeLimitProperty(): Promise<PropertyModel> {
    return this.getProperty('domibus.file.upload.maxSize');
  }

  async getCsvMaxRowsProperty(): Promise<PropertyModel> {
    return this.getPublicProperty('domibus.ui.csv.rows.max');
  }

  async getMessageLogInitialIntervalProperty(): Promise<PropertyModel> {
    return this.getPublicProperty('domibus.ui.pages.messageLogs.interval.default');
  }

  async useMessageLogLandingPage(): Promise<boolean> {
    try {
      const prop = await this.getPublicProperty('domibus.ui.pages.messageLogs.landingPage.enabled');
      return prop && prop.value && prop.value.toLowerCase() == 'true';
    } catch (ex) {
      console.log('Error reading domibus.ui.pages.messageLogs.landingPage.enabled property', ex);
      return true;
    }
  }

  async getMessageLogPageAdvancedSearchEnabledProperty() {
    const prop = await this.getPublicProperty('domibus.ui.pages.messageLogs.search.advanced.enabled');
    return prop;
  }

  async getResendButtonEnabledDelayMinutesProperty(): Promise<PropertyModel> {
    return this.getProperty('domibus.ui.resend.action.enabled.delay.minutes');
  }

  async areSecurityProfilesActive(): Promise<boolean> {
    try {
      const prop = await this.getProperty(PropertiesService.SECURITY_PROFILES_ACTIVE);
      const val = prop && prop.value ? prop.value.toString().toLowerCase() : 'false';
      return val === 'true';
    } catch (ex) {
      console.log('Error reading ' + PropertiesService.SECURITY_PROFILES_ACTIVE + ' property', ex);
      return false;
    }
  }

  async isPropertyValidationEnabled(): Promise<boolean> {
    let enabledProp = await this.getProperty('domibus.property.validation.enabled');
    return enabledProp && enabledProp.value && enabledProp.value.toLowerCase() == 'true';
  }
}

export interface PropertyModel {
  value: string;
  originalValue: string;
  usedValue: string;
  oldValue: string;
  currentValue: string;
  currentValueSet: boolean;

  timeoutId: number;

  name: string;
  type: string;
  usageText: string;
  childProperty: boolean;
  parentName: string;
  childName: string;
  composable: boolean;
  composableChildrenPattern?: string;
  withFallback: boolean;
  clusterAware: boolean;
  section: string;
  description: string;
  module: string;
  writable: boolean;
  encrypted: boolean;
}

export interface PropertyListModel {
  count: number;
  items: PropertyModel[];
}

export interface ChildPropertyMetadataModel {
  name: string;
  type: string;
  title: string;
  description: string;
  encrypted: boolean;
  required?: boolean;
}

export interface ChildPropertyCreateItemModel {
  name: string;
  type: string;
  value: string;
}

export interface ChildPropertiesCreateModel {
  suffix: string;
  properties: ChildPropertyCreateItemModel[];
}
