import {Component, Inject, ViewChild} from '@angular/core';
import {MAT_DIALOG_DATA, MatDialogRef} from '@angular/material/dialog';
import {ChildPropertiesCreateModel, ChildPropertyMetadataModel, PropertyModel} from '../properties.service';
import {AbstractControl, NgControl, NgForm, UntypedFormGroup} from '@angular/forms';
import {EditPopupBaseComponent} from '../../../common/edit-popup-base.component';

/**
 * @author Ion Perpegel
 * @since 5.0
 */
@Component({
  selector: 'app-add-child-properties-dialog',
  templateUrl: './add-child-properties-dialog.component.html'
})
export class AddChildPropertiesDialogComponent extends EditPopupBaseComponent {
  @ViewChild('editForm')
  public editForm: NgForm | UntypedFormGroup;

  property: PropertyModel;
  fields: ChildPropertyMetadataModel[] = [];
  propertySuffix = '';
  propertyValues: {[key: string]: string} = {};
  regularExpressions: Map<string, RegExp> = new Map<string, RegExp>();
  validationEnabled = false;
  suffixPattern = '';

  constructor(public dialogRef: MatDialogRef<AddChildPropertiesDialogComponent>, @Inject(MAT_DIALOG_DATA) public data: any) {
    super(dialogRef, data);

    this.property = data.property;
    this.fields = data.fields || [];
    this.regularExpressions = data.regularExpressions || new Map<string, RegExp>();
    this.validationEnabled = !!data.validationEnabled;
    this.suffixPattern = data.suffixPattern || '';
    this.fields.forEach(field => this.propertyValues[field.name] = null);
  }

  public override isFormDisabled() {
    return super.isFormDisabled() || !this.hasAtLeastOneValue() || this.hasInvalidChildValues();
  }

  isBooleanField(field: ChildPropertyMetadataModel): boolean {
    return field.type === 'BOOLEAN';
  }

  isPasswordField(field: ChildPropertyMetadataModel): boolean {
    return field.type === 'PASSWORD';
  }

  hasValue(field: ChildPropertyMetadataModel): boolean {
    const value = this.propertyValues[field.name];
    return value !== null && value !== undefined && value !== '';
  }

  hasAtLeastOneValue(): boolean {
    return this.fields.some(field => this.hasValue(field));
  }

  hasSuffixPattern(): boolean {
    return !!this.suffixPattern;
  }

  hasValidationPattern(field: ChildPropertyMetadataModel): boolean {
    return this.validationEnabled && !!this.getValidationPattern(field);
  }

  getValidationPattern(field: ChildPropertyMetadataModel): RegExp | null {
    return this.regularExpressions.get(field.type) || null;
  }

  getValidationPatternSource(field: ChildPropertyMetadataModel): string | null {
    return this.getValidationPattern(field)?.source || null;
  }

  hasInvalidChildValues(): boolean {
    return this.fields.some(field => this.hasInvalidValue(field));
  }

  hasInvalidValue(field: ChildPropertyMetadataModel): boolean {
    if (!this.validationEnabled || !this.hasValue(field)) {
      return false;
    }

    const pattern = this.getValidationPattern(field);
    if (!pattern) {
      return false;
    }

    return !pattern.test(this.propertyValues[field.name]);
  }

  shouldShowFieldErrors(fieldControl: NgControl | AbstractControl, field: ChildPropertyMetadataModel): boolean {
    return this.shouldShowErrors(fieldControl) || this.hasInvalidValue(field);
  }

  trackByFieldName(index: number, field: ChildPropertyMetadataModel): string {
    return field.name;
  }

  protected getDialogResult(): ChildPropertiesCreateModel {
    return {
      suffix: this.propertySuffix,
      properties: this.fields
        .filter(field => this.hasValue(field))
        .map(field => ({
          name: field.name,
          type: field.type,
          value: this.propertyValues[field.name],
        })),
    };
  }
}