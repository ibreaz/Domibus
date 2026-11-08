import {Component, Inject, ViewChild, ChangeDetectionStrategy} from '@angular/core';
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
  templateUrl: './add-child-properties-dialog.component.html',
  styleUrls: ['./add-child-properties-dialog.component.css'],
  changeDetection: ChangeDetectionStrategy.Eager,
  standalone: false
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
    return super.isFormDisabled() || !this.hasAtLeastOneValue() || this.hasInvalidChildValues() || this.hasMissingRequiredValues();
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

  hasRequiredFields(): boolean {
    return this.fields.some(field => field.required);
  }

  hasSuffixPattern(): boolean {
    return !!this.suffixPattern;
  }

  isRequiredField(field: ChildPropertyMetadataModel): boolean {
    return !!field.required;
  }

  hasMissingRequiredValues(): boolean {
    return this.fields.some(field => this.isRequiredField(field) && !this.hasValue(field));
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

  getFieldLabel(field: ChildPropertyMetadataModel): string {
    if (this.isDirectLeafValueField(field)) {
      return 'Value' + (this.isRequiredField(field) ? ' *' : '') + ' (' + field.type + ')';
    }

    return this.getDisplayTitle(field) + (this.isRequiredField(field) ? ' *' : '') + ' (' + field.type + ')';
  }

  isDirectLeafValueField(field: ChildPropertyMetadataModel): boolean {
    return this.fields.length === 1 && !!field?.name && field.name.includes('[');
  }

  getDisplayTitle(field: ChildPropertyMetadataModel): string {
    const title = (field.title || '').trim();
    const placeholderMatch = title.match(/^\[([^\]]+)]\s*(.*)$/);
    if (!placeholderMatch) {
      return title;
    }

    const [, placeholderName, remainder] = placeholderMatch;
    return remainder ? remainder.trim() : this.humanizeToken(placeholderName);
  }

  humanizeToken(token: string): string {
    return (token || '')
      .replace(/([a-z])([A-Z])/g, '$1 $2')
      .replace(/[._-]+/g, ' ')
      .trim()
      .replace(/\b\w/g, char => char.toUpperCase());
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