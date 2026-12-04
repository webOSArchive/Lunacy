/* Copyright 2009 Palm, Inc.  All rights reserved. */

ImagecaptureAssistant = Foundations.Class.create({
	initialize : function(params)
	{
		params.pickerAssistant.initView(this);
		this.applyCrop = this.pickerAssistant.params.crop;

		//this.pickerAssistant = pickerAssistant;
		//this.executorSpeed = 2;
	},

	setup : function()
	{
		this.cameraWidget = CameraWidget.extendElement('my_camera');

		this.cameraWidget.onCaptureSuccess =
						this._captureOkay.bind(this);
		this.cameraWidget.onCaptureFail =
						this._captureFail.bind(this);

		this.pickerAssistant.setupMenu(this);
	},

	_captureOkay : function()
	{
		var path = this.cameraWidget.savedFilename;
		var scene;
		if (this.applyCrop)
		{
			scene = PickerAssistant.getScene('imagefullcrop');
			this.controller.stageController.pushScene(scene,
			{
				pickerAssistant: this.pickerAssistant,
				path: path
			});
		}
		else
		{
			scene = PickerAssistant.getScene('imagefull');
			this.controller.stageController.pushScene(scene,
			{
				pickerAssistant: this.pickerAssistant,
				path: path
			});
		}
	},

	_captureFail : function()
	{
		Mojo.Log.error("Capture image failed!");
		this.controller.widget.showAlertDialog({
			onChoose : this.handleDialogTap.bind(this),
			title: $L('Failed to capture image!'),
			message: "",
			choices:
			[{
				label: $L('Close'),
				type: "dismiss"
			}]
		});
	},

	cleanup : function()
	{
	},
    
	// Generic UI callbacks ====================================

	handleCommand : function(event)
	{
		if (this.pickerAssistant.handleCommonCommands(event, this))
		{
			return;
		}
	}
});

