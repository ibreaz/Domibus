import {Component, Inject, OnInit, ChangeDetectionStrategy} from '@angular/core';
import { MAT_DIALOG_DATA, MatDialogRef } from '@angular/material/dialog';
import {OKDialogData} from '../DialogData';

@Component({
  selector: 'app-ok-dialog',
  templateUrl: './ok-dialog.component.html',
  styleUrls: ['./ok-dialog.component.css'],
  changeDetection: ChangeDetectionStrategy.Eager,
  standalone: false
})
export class OkDialogComponent {

  constructor(@Inject(MAT_DIALOG_DATA) public data: OKDialogData,
              public dialogRef: MatDialogRef<OkDialogComponent>) {
  }

}
