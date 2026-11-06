import { Component, OnInit, ChangeDetectionStrategy } from '@angular/core';
import { MatDialogRef } from "@angular/material/dialog";

@Component({
  selector: 'app-errorlog-details',
  templateUrl: './errorlog-details.component.html',
  styleUrls: ['./errorlog-details.component.css'],
  changeDetection: ChangeDetectionStrategy.Eager,
  standalone: false
})
export class ErrorlogDetailsComponent {

  message;

  constructor(public dialogRef: MatDialogRef<ErrorlogDetailsComponent>) { }

}
