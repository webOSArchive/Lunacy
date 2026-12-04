/* Copyright 2009 Palm, Inc.  All rights reserved. */

var AudioAssistant = Foundations.Class.create({

    initialize: function(params){   		
		PickerAssistant.initTopView(this, params);
		this._boundCallback = this._doneRendering.bind(this);
    
	},
    

    setup: function(){
        Mojo.Log.info("SongsAssistant#setup");
		this.helper = new AudioAssistantHelper();		
		
        this.query = {};
        this.pickerAssistant.setupMenu(this);
        this.query.order = "name";
		
		var params = {
			kind: "com.palm.media.audio.file:1",
			makeWhere : function(filterString){
					var whereList = [{ prop: "isRingtone",	op: "=", val: false }]
					if(filterString){
						whereList.push({ prop: "searchKey", op: "?", val: filterString, collate: "primary"});
					}
					return whereList;
				},
			watch: true,
			orderBy: "title",
		};
		var MojoDBAssistant = new Mojo.DataSource.TypedownDBDataSourceAssistant(params);
		
		var listParams = {
			templates: {
				item: 'audio/entry',
				empty: 'audio/audio-empty' 
			},
			itemsPerSegment: 25,
			uniquenessProperty: "_id",
			dataSource: new Mojo.DataSource(MojoDBAssistant),
			swipeDelete: false,
			onItemRendered : this.rowRendered.bind(this),
			decorator: this.decorator.bind(this)
		};
        this.controller.setupWidget('songslist', listParams);

		var listElement = this.controller.get('songslist');
        listElement.observe(Mojo.Event.listTap, this.handleArtSelection.bindAsEventListener(this));
        listElement.observe(Mojo.Event.filterImmediate, this.handleFilterChange.bindAsEventListener(this));

		this.renderQueue = new AudioRenderQueue(this.controller, Mojo.View.getScrollerForElement(listElement),
											this.renderItem.bind(this));
		this.cmdMenuModel = {
			      items: [
			              {
			            	  label: $L('Back'),
			            	  command: 'backkey'
			              }
			              ]
		};	    
		this.controller.setupWidget(Mojo.Menu.commandMenu, undefined, this.cmdMenuModel);
			    
		var appMenuModel = {
	        visible: true,
	        items: [Mojo.Menu.editItem,Mojo.Menu.helpItem]
	        };
		this.controller.setupWidget(Mojo.Menu.appMenu, {omitDefaultItems:true}, appMenuModel);
    },
    
	handleFilterChange: function(event){		
		this.renderQueue.pauseRendering();
		this.renderQueue.clearRenderQueue();
	},
	
	rowRendered: function(node, model){
		var requestData = {};
		requestData.model = model;
		requestData.node = node;
		requestData.assistant = this;
		
		this.renderQueue.queueItem(requestData);
	
	},
	
	_doneRendering: function(){
		this._renderingCallback();
		
	},
	
	_renderDoneFunc: function(){
		this.renderingImage.onload = null;
		this.renderingImage.onerror = null;
		this.renderingImage.onabort = null;
		this.renderingImage.onchange = null;
		
		if (this._boundCallback){
			this._boundCallback();
		}
	},
	
	
	renderItem: function(item, finishedCallback){
		var node = item.node;
		var model = item.model;
		
		var image = node.down('.img-item');
		image.src = this.albumArtUrlFormatter(model.songPictureUrl);
		
		this._renderingNode = node;
		this._renderingCallback = finishedCallback;
		

		if (!this._boundRenderDoneFunc){
			this._boundRenderDoneFunc = this._renderDoneFunc.bind(this);
		}
		
		image.onload = this._boundRenderDoneFunc;
		image.onerror = this._boundRenderDoneFunc;
		image.onabort = this._boundRenderDoneFunc;
		image.onchange = this._boundRenderDoneFunc;								
		
		this.renderingImage = image;
		
		if(image.complete){
			this._boundRenderDoneFunc();
		}
	},
	
	decorator: function(item) {
		item.songArtist =  this.artistFormatter(item.artist);
		item.album = this.albumFormatter(item.album);
		item.songPictureUrl =  this.albumArtUrlFormatter(item);
	},
	
	activate: function(){
		this.renderQueue.handleActivate();
	},
	
	deactivate: function(){
		this.renderQueue.handleDeactivate();
	},

	cleanup: function(){
		this.helper.cleanup();
	},

	requestSongsList : function(filter, widget, offset, limit){
		
		if (this.notFirstTime == undefined){
			this.notFirstTime = true;
			limit = 20;

		}
		
		// stop the rendering queue to give this request priority
		this.renderQueue.pauseRendering();
		
		this.query.offset = offset;
		this.query.limit = limit;
		this.query.filterOnArtist = true;
		
		if (filter)
			this.query.filter = filter;
		else	
			delete this.query.filter;
		
		if(this.controller == undefined){
			this.listSongsRequest.cancel()
		} else
		this.listSongsRequest = this.pickerAssistant.filesListService.listSongs(this.controller, this.query, 
			function(response){
				this.renderQueue.resumeRendering();
				this.translateResults (filter, widget, offset, response);
			}.bind(this));
	},

	translateResults : function(filter, widget, offset, response){
		
		widget.mojo.noticeUpdatedItems(offset, response.songs);
		widget.mojo.setLength(response.songsTotal);
		widget.mojo.setCount(response.songsTotal);

		this.noAudioListed = (response.songsTotal == 0 && !filter);
		this.emptyStateShowHide();
	},

	emptyStateShowHide : function()
	{
	        this.controller.get('audio-empty-div').style.display =
				(this.noAudioListed  ? "block" : "none");
	},


    
    handleArtSelection: function(event){
        var targetRow = event.originalEvent.target;


		if (targetRow.up().hasClassName('audio-list-artwork')) {
			this.helper.playRow (this.controller.get(event.originalEvent.target).up('div.palm-row'), this.controller.get('audioPlayerDiv'),
				event.item.path);

        }else{
			targetRow = event.item;

	        if (targetRow) {
				var file = {};				
	            file.fullPath = targetRow.path;
				file.iconPath = targetRow.songPictureUrl;

	            this.pickerAssistant.select(file);
	        }

		}
    },

    
    handleCommand: function(event){
    	 if (event.type === Mojo.Event.command && event.command === 'backkey') {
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
		}
        else if(this.pickerAssistant.handleCommonCommands(event, this)) {
            return;
        }
    },

	artistFormatter: function(artistName){
		var result = artistName;
		
		if (!artistName || artistName.length == 0) 
			result = $L("Unknown Artist");
		
		return result;
	},

	albumFormatter: function(albumName){
		var result = albumName;
		
		if (!albumName || albumName.length == 0) 
			result = $L("Unknown Album");
		
		return result;
	},
	
	
	albumArtUrlFormatter: function(artUrl){
		var result = null;
		
		if (artUrl.thumbnail)
			result = this.pickerAssistant.extractfsPrefix + artUrl.thumbnail.data + ":74" + ":62" + ":3";
		else
			result = "images/thumb-song.png";
		
		return result;
	},
	
});
