import {AfterViewInit, Component, Inject, ViewChild, ChangeDetectionStrategy} from '@angular/core';
import { MAT_DIALOG_DATA, MatDialogRef } from '@angular/material/dialog';
import {EditPopupBaseComponent} from '../../common/edit-popup-base.component';
import {PropertiesService, PropertyModel} from '../../properties/support/properties.service';
import {AlertService} from '../../common/alert/alert.service';
import {DatatableComponent} from '@swimlane/ngx-datatable';
import {getBackendPluginDisplayName} from '../support/backend-plugin-display-name';

/**
 * @author Ion Perpegel
 * @since 5.1
 *
 * In charge of enabling and disabling backend connectors
 */
@Component({
  selector: 'manageBackends-form',
  templateUrl: 'manageBackends-form.component.html',
  styleUrls: ['manageBackends-form.component.css'],
  changeDetection: ChangeDetectionStrategy.Eager,
  standalone: false
})
export class ManageBackendsComponent extends EditPopupBaseComponent {

  @ViewChild(DatatableComponent) table: DatatableComponent;

  formTitle: string;

  backendConnectors: Array<{ name: string, displayName: string, active: boolean, enabledPropertyName: string, version: string, versionTitle: string, versionLabel: string | null, buildTimeLabel: string | null }> = [];
  selected: any[];

  constructor(public dialogRef: MatDialogRef<ManageBackendsComponent>, @Inject(MAT_DIALOG_DATA) public data: any,
              private propertiesService: PropertiesService, private alertService: AlertService) {
    super(dialogRef, data);

    this.selected = [];
    this.backendConnectors = (data.backendConnectors || []).map((backendConnector: { name: string, active: boolean, enabledPropertyName: string, version: string }) => ({
      ...backendConnector,
      displayName: getBackendPluginDisplayName(backendConnector.name),
      ...this.splitVersion(backendConnector.version)
    }));
    this.formTitle = 'Manage Plugins';
  }

  ngAfterViewInit() {
    this.dialogRef.afterOpened().subscribe(() => {
      this.dialogRef.updateSize('980px');
      this.recalculateTable();
      window.setTimeout(() => this.recalculateTable(), 0);
      window.setTimeout(() => this.recalculateTable(), 120);
    });
  }

  private recalculateTable() {
    this.table?.recalculate();
    window.dispatchEvent(new Event('resize'));
  }

  private splitVersion(version: string): { versionTitle: string, versionLabel: string | null, buildTimeLabel: string | null } {
    if (!version) {
      return {versionTitle: '-', versionLabel: null, buildTimeLabel: null};
    }

    const match = version.match(/^(.*?) Version \[(.*?)\] Build-Time \[(.*?)\]$/);
    if (!match) {
      return {versionTitle: version, versionLabel: null, buildTimeLabel: null};
    }

    return {
      versionTitle: match[1],
      versionLabel: `Version ${match[2]}`,
      buildTimeLabel: `Build-Time ${match[3]}`
    };
  }

  async toggleActive(row: { name: string, displayName: string, active: boolean, enabledPropertyName: string, version: string, versionTitle: string, versionLabel: string | null, buildTimeLabel: string | null }) {
    let newValue = row.active;
    let newValueText = `${(newValue ? 'enabled' : 'disabled')}`;

    try {
      let propName = row.enabledPropertyName;
      if (!propName) {
        throw new Error(`Backend connector doesn't have a property for enabled!`);
      }
      let prop: PropertyModel = await this.propertiesService.getProperty(propName);
      prop.value = newValue + '';
      await this.propertiesService.updateProperty(prop);

      row.active = newValue;
      this.alertService.success(`Backend connector <b>${row.displayName}</b> was successfully ${newValueText}.`);
    } catch (err) {
      row.active = !newValue;
      this.alertService.exception(`Backend connector <b>${row.displayName}</b> could not be ${newValueText}.`, err);
    }
  }

  onSubmitForm() {
  }

}
