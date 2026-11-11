import {
  AfterViewChecked,
  AfterViewInit,
  ChangeDetectorRef,
  Component,
  OnInit,
  TemplateRef,
  ViewChild,
  ChangeDetectionStrategy
} from '@angular/core';
import {AlertService} from '../common/alert/alert.service';
import {
  ChildPropertiesCreateModel,
  PropertiesService,
  PropertyListModel,
  PropertyModel
} from './support/properties.service';
import {SecurityService} from '../security/security.service';
import mix from '../common/mixins/mixin.utils';
import BaseListComponent from '../common/mixins/base-list.component';
import {ServerPageableListMixin} from '../common/mixins/pageable-list.mixin';
import FilterableListMixin from '../common/mixins/filterable-list.mixin';
import {HttpClient} from '@angular/common/http';
import {ApplicationContextService} from '../common/application-context.service';
import {ComponentName} from '../common/component-name-decorator';
import {DialogsService} from '../common/dialogs/dialogs.service';
import {
  AddChildPropertiesDialogComponent
} from './support/add-child-properties-dialog/add-child-properties-dialog.component';
import {ServerSortableListMixin} from '../common/mixins/sortable-list.mixin';

@Component({
  // moduleId: module.id,
  templateUrl: 'properties.component.html',
  styleUrls: ['properties.component.css'],
  providers: [PropertiesService],
  changeDetection: ChangeDetectionStrategy.Eager,
  standalone: false
})
@ComponentName('Domibus Properties')
export class PropertiesComponent extends mix(BaseListComponent)
  .with(FilterableListMixin, ServerPageableListMixin, ServerSortableListMixin)
  implements OnInit, AfterViewInit, AfterViewChecked {

  showGlobalPropertiesControl: boolean;

  @ViewChild('propertyNameTpl') propertyNameTpl: TemplateRef<any>;
  @ViewChild('parentPropertyTpl') parentPropertyTpl: TemplateRef<any>;
  @ViewChild('propertyValueTpl') propertyValueTpl: TemplateRef<any>;
  private inLostFocus: boolean;

  constructor(private applicationService: ApplicationContextService, private http: HttpClient, private propertiesService: PropertiesService,
              private alertService: AlertService, private securityService: SecurityService, private changeDetector: ChangeDetectorRef,
              private dialogsService: DialogsService) {
    super();
  }

  async ngOnInit() {
    super.ngOnInit();

    super.filter = {propertyName: '', showDomain: true, type: null, module: null, value: null, writable: true};
    this.showGlobalPropertiesControl = this.securityService.isCurrentUserSuperAdmin();

    this.propertiesService.loadPropertyTypes();
    this.filterData();
  }

  protected get GETUrl(): string {
    return PropertiesService.PROPERTIES_URL;
  }

  ngAfterViewInit() {
    this.columnPicker.allColumns = [
      {
        cellTemplate: this.propertyNameTpl,
        name: 'Property Name',
        prop: 'name',
        showInitially: true,
        width: 420,
        minWidth: 410
      },
      {
        cellTemplate: this.parentPropertyTpl,
        name: 'Parent Property',
        prop: 'parentName',
        showInitially: false,
        width: 260,
        minWidth: 220,
        sortable: false
      },
      {
        name: 'Type',
        prop: 'type',
        showInitially: true,
        width: 140,
        minWidth: 130
      },
      // {
      //   name: 'Description',
      //   prop: 'description',
      //   width: 100,
      //   minWidth: 100,
      //   sortable: false
      // },
      {
        name: 'Module',
        prop: 'module',
        width: 100,
        minWidth: 90,
      },
      // {
      //   name: 'Section',
      //   prop: 'section',
      //   width: 100,
      //   minWidth: 90,
      //   sortable: false
      // },
      {
        name: 'Usage',
        prop: 'usageText',
        showInitially: true,
        width: 200,
        minWidth: 190
      },
      {
        name: 'With Fallback',
        prop: 'withFallback',
        width: 80,
        minWidth: 70,
        sortable: false
      },
      {
        name: 'Is Writable',
        prop: 'writable',
        width: 80,
        minWidth: 70,
        sortable: false
      },
      {
        name: 'Is Encrypted',
        prop: 'encrypted',
        width: 80,
        minWidth: 70,
        sortable: false
      },
      {
        name: 'Is Composable',
        prop: 'composable',
        width: 80,
        minWidth: 70,
        sortable: false
      },
      {
        cellTemplate: this.propertyValueTpl,
        name: 'Property Value',
        prop: 'value',
        showInitially: true,
        width: 370,
        minWidth: 370,
        sortable: false
      },

    ];

    const defaultColumns = this.columnPicker.allColumns.filter(col => col.showInitially);
    this.columnPicker.initColumns(this.columnPicker.allColumns, defaultColumns, this.name);
  }

  ngAfterViewChecked() {
    this.changeDetector.detectChanges();
  }

  private passwordMask = '*****';

  public setServerResults(result: PropertyListModel) {
    super.count = result.count;
    let rows = result.items;
    rows.forEach(row => {
      row.originalValue = row.value;
    });
    super.rows = rows;
  }

  onPropertyValueFocus(row: PropertyModel) {
    if (row.timeoutId) {
      clearTimeout(row.timeoutId);
      row.timeoutId = null;
      return;
    }
    row.currentValueSet = true;
    row.currentValue = row.value;
    this.alertService.clearAlert();
  }

  onPropertyValueBlur(row: PropertyModel) {
    row.timeoutId = window.setTimeout(() => {
      this.revertProperty(row);
      row.timeoutId = null;
    }, 500);
  }

  canUpdate(row: PropertyModel): boolean {
    if (row && !row.currentValueSet) {
      return false;
    }
    return row && row.currentValue != row.value;
  }

  async updateProperty(row: PropertyModel) {
    try {
      row.oldValue = row.currentValue;
      row.currentValue = row.value;
      await this.propertiesService.updateProperty(row, this.filter.showDomain);
      row.originalValue = row.usedValue;
      const isSecurityProfilesActiveProperty = row?.name === PropertiesService.SECURITY_PROFILES_ACTIVE;
      if (isSecurityProfilesActiveProperty) {
        this.alertService.success('Successfully updated the property ' + row.name + '. Please check the PMode and Parties configurations.');
      } else {
        this.alertService.success('Successfully updated the property ' + row.name);
      }
    } catch (ex) {
      row.currentValue = row.oldValue;
      this.revertProperty(row);
      if (!ex.handled) {
        this.alertService.exception('Could not update property: ', ex);
      }
    }
  }

  revertProperty(row: PropertyModel) {
    row.value = row.currentValue;
  }

  get csvUrl(): string {
    return PropertiesService.PROPERTIES_URL + '/csv' + '?' + this.createAndSetParameters();
  }

  canWriteProperty(row: PropertyModel) {
    return row.writable && !row.composable;
  }

  async addChildProperties(property: PropertyModel) {
    if (!this.propertiesService.regularExpressions.size) {
      await this.propertiesService.loadPropertyTypes();
    }
    const fields = await this.propertiesService.getChildrenPropertyMetadata(property.name);
    const validationEnabled = await this.propertiesService.isPropertyValidationEnabled();
    const suffixWhitelistProperty = await this.propertiesService.getProperty('domibus.userInput.whiteList');
    const data = await this.dialogsService.openAndThen(AddChildPropertiesDialogComponent, {
      data: {
        property,
        fields,
        regularExpressions: this.propertiesService.regularExpressions,
        validationEnabled,
        suffixPattern: suffixWhitelistProperty?.value,
      }
    });
    if (!data) {
      return;
    }

    const duplicateChildPropertyName = await this.findExistingChildPropertyName(property.name, data.suffix, fields);
    if (duplicateChildPropertyName) {
      this.alertService.error('A child property with this suffix already exists: ' + duplicateChildPropertyName);
      return;
    }

    try {
      await this.propertiesService.createChildProperties(property.name, data as ChildPropertiesCreateModel, this.filter.showDomain);
      this.filterData();
      this.alertService.success('Successfully added child properties for ' + property.name + '.' + data.suffix);
    } catch (e) {
      this.alertService.exception(`Error trying to add child properties for ${property.name}.`, e);
    }
  }

  canDeleteChildGroup(row: PropertyModel): boolean {
    if (!row?.childProperty || !row.writable) {
      return false;
    }

    if (this.isDirectLeafChild(row)) {
      return true;
    }

    const groupSuffix = this.getChildGroupSuffix(row);
    const childLeafName = this.getChildLeafName(row);
    if (!groupSuffix || !childLeafName) {
      return false;
    }

    return childLeafName === this.getAnchorChildName(row.parentName, groupSuffix);
  }

  async deleteChildProperties(row: PropertyModel) {
    const suffix = this.getChildGroupSuffix(row);
    if (!suffix) {
      this.alertService.error('Could not determine the child group suffix to delete.');
      return;
    }

    try {
      await this.propertiesService.deleteChildProperties(row.parentName, suffix, this.filter.showDomain);
      this.filterData();
      this.alertService.success('Successfully deleted child properties for ' + row.parentName + '.' + suffix);
    } catch (e) {
      this.alertService.exception(`Error trying to delete child properties for ${row.parentName}.${suffix}.`, e);
    }
  }

  async propertyExists(propertyName: string): Promise<boolean> {
    try {
      const existing = await this.propertiesService.getProperty(propertyName);
      return existing != null;
    } catch (ex) {
      return false;
    }
  }

  syncValues(row: PropertyModel) {
    row.value = row.usedValue;
    this.updateProperty(row);
  }

  private async findExistingChildPropertyName(parentPropertyName: string, suffix: string,
                                              fields: {name: string}[]): Promise<string | null> {
    for (const field of fields) {
      const concretePropertyName = parentPropertyName + '.' + suffix + '.' + field.name;
      if (await this.propertyExists(concretePropertyName)) {
        return concretePropertyName;
      }
    }

    return null;
  }

  private getAnchorChildName(parentPropertyName: string, groupSuffix: string): string | null {
    return this.rows
      .filter(row => row?.childProperty)
      .filter(row => row.parentName === parentPropertyName)
      .filter(row => this.getChildGroupSuffix(row) === groupSuffix)
      .map(row => this.getChildLeafName(row))
      .filter((leafName): leafName is string => !!leafName)
      .sort((left, right) => left.localeCompare(right))[0] || null;
  }

  private getChildLeafName(row: PropertyModel): string | null {
    if (this.isDirectLeafChild(row)) {
      return row?.childName || null;
    }

    const childName = row?.childName;
    if (!childName) {
      return null;
    }

    const firstSeparatorIndex = childName.indexOf('.');
    if (firstSeparatorIndex < 0 || firstSeparatorIndex === childName.length - 1) {
      return null;
    }

    return childName.substring(firstSeparatorIndex + 1);
  }

  private getChildGroupSuffix(row: PropertyModel): string | null {
    if (this.isDirectLeafChild(row)) {
      return row?.childName || null;
    }

    const childName = row?.childName;
    if (!childName) {
      return null;
    }

    const firstSeparatorIndex = childName.indexOf('.');
    if (firstSeparatorIndex <= 0) {
      return null;
    }

    return childName.substring(0, firstSeparatorIndex);
  }

  private isDirectLeafChild(row: PropertyModel): boolean {
    if (!row?.childProperty || !row?.parentName) {
      return false;
    }

    const parentRow = this.rows.find(candidate => candidate?.name === row.parentName);
    return parentRow?.composableChildrenPattern === 'DIRECT_LEAF_TEMPLATE';
  }
}


