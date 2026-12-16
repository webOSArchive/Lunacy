/* Copyright 2009 Palm, Inc.  All rights reserved. */

FilesAssistant = Foundations.Class.create({

    initialize: function(params){
        PickerAssistant.initTopView(this, params);
		this.dateNow = new Date();
    },
    
    setup: function() {
		var self = this;
		var extensions = this.pickerAssistant.params.extensions || [];
		var params = {
			kind: "com.palm.media.misc.file:1",
			watch: true,
			orderBy: (extensions.length > 1 ? undefined : "name"),
			makeWhere : function(filterString){
					var whereList = [];
					if(extensions.length) {
						whereList.push({prop: "extension",	op: "=", val: extensions.length === 1 ? extensions[0] : extensions});
					}
					if(filterString){
						whereList.push({ prop: "searchKey",	op: "?", val: filterString, collate: "primary" });
					}
					return whereList;
				}
		};
		var MojoDBAssistant = new Mojo.DataSource.TypedownDBDataSourceAssistant(params);
		
		var listParams = {
			templates: {
				item: 'files/file-entry',
				empty: 'files/file-empty'
			},
			itemsPerSegment: 25,
			uniquenessProperty: "_id",
			dataSource: new Mojo.DataSource(MojoDBAssistant),
			swipeDelete: false,
			decorator: this.formatItem.bind(this)
		};

        this.controller.setupWidget('palm-filepicker-files-list', listParams);
        this.controller.listen('palm-filepicker-files-list', Mojo.Event.listTap, this.handleTap.bindAsEventListener(this));
        this.pickerAssistant.setupMenu(this);
        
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
    
    handleTap: function(event){
        // Create the return value
        var file = {};
        file.fullPath = event.item.path;
		file.size = event.item.size;
        
        // Special test for launching
        if (!this.handleTest(this.pickerAssistant.params._test)) {
            this.pickerAssistant.select(file);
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
        else if (this.pickerAssistant.handleCommonCommands(event, this)) {
            return;
        }
    },
    
    // Weird actually we have a dummy propery that we don't use
    // Instead we simply update the existing item.
    formatItem: function(item){
        //item.fileFormatted = Formatter.splitFile(item.otherName);
        item.fileNameFormatted = item.name;
        if (item.extension) {
            item.fileNameFormatted += '.';
            item.fileExtensionFormatted = item.extension.substr(0, 4);
        }
        item.imageSrcFormatted = 'images/' + Formatter.getImageSrc(item.extension ? item.extension.toLowerCase() : undefined) + '.png';
        
        if (item.modifiedTime) {
            // Date stored in UTC time in seconds. Covert into MilliSeconds.
            var fileDate = new Date(parseInt(item.modifiedTime) * 1000);
            item.fileDateFormatted = Formatter.formatTimestamp(this.dateNow, fileDate);
        }
        
        if (item.size) {
            item.fileSizeFormatted = Formatter.formatSize(item.size);
        }
    },
});

/**
 * Special test used when _test is added as an input parameters
 * This allows testing calling filepicker from the filepicker
 *
 * @param {Object} test
 */
FilesAssistant.prototype.handleTest = function(test){
    switch (test) {
        case 1:
            Mojo.FilePicker.pickFile({
				defaultKind: 'file',
                _mockData: [{
                    name: "simple.txt",
                    size: 2 * 1024,
                    date: 1012054000,
                    type: "document.txt"
                }],
                onSelect: function(file){
                    info('onSelect: %j', file);
                },
                onCancel: function(file){
                    info('onCancel');
                }
            }, this.controller.stageController);
            return true;
        case 2:
            Mojo.FilePicker.pickFile({
				defaultKind: 'file',
                _test: 1,
                _mockData: [{
                    name: "Choose me to call filepicker again",
                    size: 0,
                    date: 1012054000,
                    type: "document.other"
                }],
                onSelect: function(file){
                    info('onSelect: %j', file);
                },
                onCancel: function(file){
                    info('onCancel');
                }
            }, this.controller.stageController);
            return true;
        default:
            return false;
    }
};
