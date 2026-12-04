/* Copyright 2009 Palm, Inc.  All rights reserved. */


ImagefullcropAssistant = Foundations.Class.create
({
	initialize: function(params)
	{
		params.pickerAssistant.initView(this);
		this.path = params.path;
		this.cropParams = this.pickerAssistant.params.crop;
		this.mediaSyncedImage = false;
	},
	
	setup: function()
	{
		this.element = this.controller.get('image_flipviewcrop_full');

		this.element.height = Mojo.Environment.DeviceInfo.screenWidth; //this.controller.window.innerHeight;
		this.element.width = Mojo.Environment.DeviceInfo.screenHeight; //this.controller.window.innerWidth;
		this.element.style.height = this.element.height + "px";
		this.element.style.width = this.element.width + "px";
		
		if(this.pickerAssistant.isMediaSynced(this.path)) {
			this.mediaSyncedImage = true;
			this.path = "file://"+this.pickerAssistant.extractfsPrefix+encodeURIComponent(this.path)+":720:720:3";
		}
		
		var params = {
			source: this.path,
			html: this.cropParams.hideIcon ? 
			        this.pickerAssistant.getActionName() :
                    (this.pickerAssistant.getActionName() +
    				'<div class="palm-filepicker-' +
    				this.pickerAssistant.getActionType() +
    				'-icon"></div>'),
			width: this.cropParams.width,
			height: this.cropParams.height,
			limitZoom: false,
			callback: this._cropDone.bind(this)
		};
		
		if(this.cropParams.background) { params.background = this.cropParams.background; }
		
		this.controller.setupWidget(this.element.id, params);
		this.cmdMenuModel = {
			      items: [
			              {
			            	  label: $L('Back'),
			            	  command: 'backkey'
			              }
			              ]
		};	    
		this.controller.setupWidget(Mojo.Menu.commandMenu, undefined, this.cmdMenuModel);
		
		this.pickerAssistant.setupMenu(this);
	},
	
	_cropDone: function(cropParams, fullCropParams)
	{
		var absolutePath = this.path.sub('file://', '');
		this.res =
		{
			fullPath: absolutePath,
			iconPath: this.pickerAssistant.extractfsPrefix +
					absolutePath + ":0:0:",
			cropInfo:
			{
				window: cropParams,
				full: fullCropParams
			},
			attachmentType: 'image'
		};
		if(this.mediaSyncedImage)
			this.convertImage(absolutePath,this.convertedImage.bind(this));
		else
			this.pickerAssistant.select(this.res);
	},
	
	/**
	 * Calling System Service to convert the image
	 */
	convertImage: function(url,callback) {
		this.controller.serviceRequest(
			'palm://com.palm.systemservice/', {
			method: 'wallpaper/convert',
			parameters: {
				source: url,
				destType: "jpg",
			},
			onSuccess: callback,
			onFailure: callback
		});
	},
	
	convertedImage: function(response) {
		if(response.returnValue && response.conversionResult) {
			this.res.fullPath = response.conversionResult.dest;
			this.pickerAssistant.select(this.res);
		}
		else {
			//Show an error dialog.
			Mojo.Log.error("SystemUI-FilePicker -- Error in Sys Service Image Convertion call "+ Object.toJSON(response));
			this.controller.showAlertDialog({
			onChoose : function(value) {this.controller.stageController.popScene();}.bind(this),
			message: $L('Unable to attach image!'),
			choices:
			[{
				label: $L('Close'),
				type: "dismiss",
				value: 'dismissed'
			}]
		});
		}
	},

	aboutToActivate : function(callback)
	{
		this.controller.enableFullScreenMode(true);
		callback();
	},

	deactivate : function()
	{
		this.controller.enableFullScreenMode(false);
	},
	
	handleCommand: function(event)
	{
		if (event.type === Mojo.Event.command && event.command === 'backkey') {
  			Mojo.Event.send(this.controller.sceneElement, Mojo.Event.back);
  			return;
  		}
		else if (this.pickerAssistant.handleCommonCommands(event))
		{
			return;
		}
	}
});

