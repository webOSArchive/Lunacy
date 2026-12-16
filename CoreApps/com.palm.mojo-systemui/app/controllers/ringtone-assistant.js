/* Copyright 2009 Palm, Inc.  All rights reserved. */

var RingtoneAssistant = Foundations.Class.create({

    initialize: function(params){ 
		Mojo.Log.info("RingtoneAssistant initialize: params %j", params);
		PickerAssistant.initTopView(this, params);
		this.curSelected = {
			fullPath: params.params.filePath
		};
		Mojo.Log.info("RingtoneAssistant initialize: cur selected %s", this.curSelected.fullPath);
		this.spinnerModel = {spinning: false};
	},   

    setup: function(){
		this.controller.setupWidget('copy_spinner', 
			{spinnerSize: Mojo.Widget.spinnerLarge}, this.spinnerModel);
		
	    this.cmdMenuModel = {
	      items: [{
	        icon: 'add-ringtone',
	        label: 'Add',
	        command: 'add-ringtone'
	      },
	      {
		        label: $L('Back'),
		        command: 'backkey'
		   }
	      ]
	    };
	    
	    this.controller.setupWidget(Mojo.Menu.commandMenu, undefined, this.cmdMenuModel);
  
        Mojo.Log.info("RingtoneAssistant#setup");
		this.helper = new AudioAssistantHelper();
		
		var params = {
			kind: "com.palm.media.audio.file:1",
			makeWhere : function(filterString){
						var whereList = [{ prop: "isRingtone", op: "=", val: true }]
						if(filterString){
							whereList.push({ prop: "searchKey", op: "?", val: filterString, collate: "primary" });
						}
						return whereList;
					},
				watch: true,
				orderBy: "title",
		};
		var MojoDBAssistant = new Mojo.DataSource.TypedownDBDataSourceAssistant(params);
		
		var listParams = {
			templates: {
				item: 'ringtone/entry',
			},
			itemsPerSegment: 25,
			uniquenessProperty: "_id",
			dataSource: new Mojo.DataSource(MojoDBAssistant),
			swipeDelete: {autoConfirm: false,
						  preventProperty: "currentRingtone"
						 },
			decorator: this.decorator.bind(this)
		};

		if (!this.controller.document.body.hasClassName("file-picker")) {
			this.controller.document.body.addClassName("file-picker");
		}
		
        this.controller.setupWidget('ringtonelist', listParams);
       	this.controller.listen('ringtonelist', Mojo.Event.listTap, this.handleSelection.bindAsEventListener(this));
		this.controller.listen('ringtonelist', Mojo.Event.listDelete, this.handleDelete.bindAsEventListener(this));
		
		var appMenuModel = {
	        visible: true,
	        items: [Mojo.Menu.editItem,Mojo.Menu.helpItem]
	        };
		this.controller.setupWidget(Mojo.Menu.appMenu, {omitDefaultItems:true}, appMenuModel);
    }, 
	
	cleanup: function() {
		Mojo.Log.info("Ringtones: cleanup");
		this.helper.cleanup();
	},	
	
	deactivate: function() {
		Mojo.Log.info("Ringtones: deactivate");
		this.helper.deactivate();
	},
    
	addRingtoneSelect: function(){
        Mojo.Log.info("Add ")
		var params = {
    		onSelect: this.addRingtone.bind(this),
			kinds: ['audio'],
			defaultKind: 'audio',
			onCancel: function(){ Mojo.Log.info("Canceled"); }
		};

		Mojo.FilePicker.pickFile(params, this.controller.stageController);
    },
	
    addRingtone: function(file) {
		
		if(!file || !file.fullPath)
			return;
			
		if (this.controller === undefined) {
            this.addRingtoneRequest.cancel();
        }
        else {
			// show spinner while file is copied
			this.controller.get('spinner_scene').show();
			this.controller.showWidgetContainer('spinner_scene');
			this.spinnerModel.spinning = true;
			this.controller.modelChanged(this.spinnerModel);
			
            this.addRingtoneRequest = SysPrefService.addRingtone(
										this.controller, file.fullPath, 
										this.addRingtoneCB.bind(this), 
										this.addRingtoneErrorCB.bind(this));
        }
    },
	
	addRingtoneCB: function(response) {
		Mojo.Log.info("addRingtoneCB " + Object.toJSON(response));
		this.stopSpinner();
	},
	
	addRingtoneErrorCB: function() {
		this.stopSpinner();

		// show error alert
		this.controller.showAlertDialog({
			onChoose: function(){},
			title: $L("Error"),
			message: $L("Adding ringtone failed. File may already exist."),
			choices: [{label: $L("OK"), value: "accept"}]
		});
		
	},
	
	stopSpinner: function() {
		this.controller.hideWidgetContainer('spinner_scene');
		this.controller.get('spinner_scene').hide();
		this.spinnerModel.spinning = false;
		this.controller.modelChanged(this.spinnerModel);
	},
	
	decorator: function(item) {
		item.ringtonePictureUrlFormatted = this.pictureUrlFormatter(item);
		item.ringtoneNameFormatted = this.nameFormatter(item);
		item.selectedFormatted = this.selectedFormatter(item);
	},
	
	pictureUrlFormatter: function(artUrl){
		var result;

		if (artUrl.thumbnail && artUrl.thumbnail.data)
			result = this.pickerAssistant.extractfsPrefix +
				artUrl.thumbnail.data + ":77" + ":65" + ":3";
		else
			result = "images/thumb-song.png";	

		return result;
	},
	
	nameFormatter: function(item){
		if (item != undefined && item.title != undefined 
			&& item.title.length > 0) {	
			return item.title;
		}
		else {		
			return $L("Unknown");
		}
	},
	
	selectedFormatter: function(item){
		if (item.path && this.curSelected.fullPath && 
			this.curSelected.fullPath.indexOf(item.path) >= 0) 
		{
			Mojo.Log.info("selectedFormatter: returning selected-ringtone %s", item.path)
			this.curSelected.name = item.title;
			item.currentRingtone = true;
			return "selected-ringtone";
		}
		else {
			item.currentRingtone = false;
			return "not-selected-ringtone";
		}
	},
	
	handleDelete: function(event) {
		SysPrefService.deleteRingtone(this.controller, event.item.path, function(response){
					Mojo.Log.info("DELETE ringtone resp: " + response.returnValue);
				});
		
	},
    
    handleSelection: function(event){
        Mojo.Log.info("RingtoneAssistant#handleSelection");
		var targetRow = event.originalEvent.target;

		if (targetRow.up().hasClassName('audio-list-artwork')) {
			this.helper.playRow (this.controller.get(event.originalEvent.target).up('div.palm-row'), this.controller.get('audioPlayerDiv'),
									event.item.path);
        }
		else {
			if (this.curSelected.fullPath && event.item.path && 
				this.curSelected.fullPath.indexOf(event.item.path) >= 0) 
			{
				// if user selected already selected ringtone, do nothing
				Mojo.Log.info("handleSelection: same ringtone selected - returning")
				return;
			}
			
			this.curSelected.fullPath = event.item.path;
			this.curSelected.name = event.item.title;
			
			// find the currently selected div element
			var selectedRingtones = this.controller.get('ringtonelist').querySelectorAll('div.selected-ringtone')
			
			if (selectedRingtones && selectedRingtones.length > 0) {
				// change it's class to not-selected-ringtone
				selectedRingtones[0].removeClassName('selected-ringtone');
				selectedRingtones[0].addClassName('not-selected-ringtone');
			}
			
			var el = this.controller.get(event.originalEvent.target).up('div.palm-row');
			if (el) {
				Mojo.Log.info("El %s", el)
				var ringtoneDiv = el.down('div.current-ringtone');
				Mojo.Log.info("handleSelection ringtoneDiv %s ", ringtoneDiv)	
				if (ringtoneDiv) {
					ringtoneDiv.removeClassName('not-selected-ringtone');
					ringtoneDiv.addClassName('selected-ringtone');
				}
			}
			this.pickerAssistant.select(this.curSelected);
		}
    },
    
    handleCommand: function(event){
		if (event.type === Mojo.Event.command && event.command === 'add-ringtone') {
			this.addRingtoneSelect();
			return;
		}
		else if (event.type === Mojo.Event.command && event.command === 'backkey') {
			Mojo.Event.send(this.controller.sceneElement, Mojo.Event.back);
			return;
		}
		else if (event.type === Mojo.Event.commandEnable) {
			switch (event.command) {
				case Mojo.Menu.copyCmd:
				case Mojo.Menu.cutCmd:
				case Mojo.Menu.pasteCmd:
					event.preventDefault();
					break;
				case Mojo.Menu.helpCmd:
					if(this.pickerAssistant.params._hasCommandCallback)
						event.stopPropagation();
					else
						event.preventDefault();
					break;
				default:
					break;
			}
			return;
		}
		
        if (this.pickerAssistant.handleCommonCommands(event, this)) {
			return;
		}
    }
	
});
