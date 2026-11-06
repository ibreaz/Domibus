import {ChangeDetectorRef, Component, OnInit, ChangeDetectionStrategy} from '@angular/core';
import { MatDialogRef } from '@angular/material/dialog';

@Component({
  selector: 'app-message-dialog',
  templateUrl: './message-dialog.component.html',
  styleUrls: ['./message-dialog.component.css'],
  changeDetection: ChangeDetectionStrategy.Eager,
  standalone: false
})
export class MessageDialogComponent {

  message: any;
  currentSearchSelectedSource: any;

  constructor(public dialogRef: MatDialogRef<MessageDialogComponent>, private changeDetector: ChangeDetectorRef) {
  }

  ngAfterViewChecked() {
    this.changeDetector.detectChanges();
  }

}
